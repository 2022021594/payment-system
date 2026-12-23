package com.example.payment.payment;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {

	private final PaymentRepository paymentRepository;

	private final PaymentHistoryRepository paymentHistoryRepository;

	private final PaymentGateway paymentGateway;

	public PaymentService(PaymentRepository paymentRepository, PaymentHistoryRepository paymentHistoryRepository,
			PaymentGateway paymentGateway) {
		this.paymentRepository = paymentRepository;
		this.paymentHistoryRepository = paymentHistoryRepository;
		this.paymentGateway = paymentGateway;
	}

	@Transactional
	public Payment create(String orderId, long amount) {
		if (paymentRepository.findByOrderId(orderId).isPresent()) {
			throw new DuplicateOrderException(orderId);
		}
		Payment payment;
		try {
			// 동시 요청이 위 확인을 함께 통과해도 DB 유니크 제약이 막는다.
			payment = paymentRepository.saveAndFlush(new Payment(orderId, amount));
		}
		catch (DataIntegrityViolationException e) {
			throw new DuplicateOrderException(orderId);
		}
		paymentHistoryRepository.save(PaymentHistory.created(payment));
		return payment;
	}

	@Transactional(readOnly = true)
	public Payment getById(Long id) {
		return paymentRepository.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
	}

	@Transactional(readOnly = true)
	public Payment getByOrderId(String orderId) {
		return paymentRepository.findByOrderId(orderId).orElseThrow(() -> new PaymentNotFoundException(orderId));
	}

	/**
	 * 결제를 승인한다. PG가 거절하면 예외 없이 FAILED로 저장한다.
	 * 행 잠금을 잡은 채 PG를 호출하므로 같은 결제가 두 번 승인 요청되지 않는다.
	 */
	@Transactional
	public Payment approve(Long id) {
		Payment payment = paymentRepository.findByIdForUpdate(id).orElseThrow(() -> new PaymentNotFoundException(id));
		if (payment.getStatus() != PaymentStatus.READY) {
			throw new InvalidPaymentStateException(payment.getStatus(), PaymentStatus.APPROVED);
		}
		PaymentGatewayResult result = paymentGateway.approve(payment.getOrderId(), payment.getAmount());
		PaymentEvent event;
		if (result.approved()) {
			payment.approve();
			event = PaymentEvent.APPROVED;
		}
		else {
			payment.fail();
			event = PaymentEvent.APPROVAL_REJECTED;
		}
		paymentHistoryRepository.save(PaymentHistory.of(payment, event, PaymentStatus.READY, payment.getAmount(), result));
		return payment;
	}

	/** 남은 금액을 전부 취소한다. 취소 요청 ID는 새로 만든다. 규칙은 {@link #cancel(Long, long, String)}과 같다. */
	@Transactional(noRollbackFor = PaymentCancelRejectedException.class)
	public Payment cancel(Long id) {
		return cancel(id, newCancelRequestId());
	}

	/** 남은 금액을 전부 취소한다. 규칙은 {@link #cancel(Long, long, String)}과 같다. */
	@Transactional(noRollbackFor = PaymentCancelRejectedException.class)
	public Payment cancel(Long id, String cancelRequestId) {
		Payment payment = findForCancel(id);
		return requestCancel(payment, payment.getCancelableAmount(), cancelRequestId);
	}

	/** 결제 금액 중 {@code amount}원을 취소한다. 취소 요청 ID는 새로 만든다. */
	@Transactional(noRollbackFor = PaymentCancelRejectedException.class)
	public Payment cancel(Long id, long amount) {
		return cancel(id, amount, newCancelRequestId());
	}

	/**
	 * 결제 금액 중 {@code amount}원을 취소한다. PG가 취소에 성공했을 때만 상태와 누적 취소 금액을 바꾸고,
	 * 거절되면 그대로 둔 채 거절 이력을 남기고 {@link PaymentCancelRejectedException}을 던진다.
	 * 행 잠금을 잡은 채 잔액을 확인하므로 동시 요청이 결제 금액을 넘겨 취소하지 못한다.
	 * <p>
	 * {@code cancelRequestId}는 PG에 그대로 넘겨 PG가 중복 취소를 막게 한다. PG 취소 성공 후 DB 저장이 실패해
	 * 같은 ID로 재시도하면, PG는 다시 환불하지 않고 처음 결과를 돌려주며 DB에는 한 번만 반영된다.
	 */
	@Transactional(noRollbackFor = PaymentCancelRejectedException.class)
	public Payment cancel(Long id, long amount, String cancelRequestId) {
		return requestCancel(findForCancel(id), amount, cancelRequestId);
	}

	static String newCancelRequestId() {
		return UUID.randomUUID().toString();
	}

	private Payment findForCancel(Long id) {
		Payment payment = paymentRepository.findByIdForUpdate(id).orElseThrow(() -> new PaymentNotFoundException(id));
		payment.validateCancelable();
		return payment;
	}

	private Payment requestCancel(Payment payment, long amount, String cancelRequestId) {
		payment.validateCancel(amount);
		PaymentStatus fromStatus = payment.getStatus();
		PaymentGatewayResult result = paymentGateway.cancel(payment.getOrderId(), amount, cancelRequestId);
		if (!result.approved()) {
			paymentHistoryRepository.save(
					PaymentHistory.of(payment, PaymentEvent.CANCEL_REJECTED, fromStatus, amount, result));
			throw new PaymentCancelRejectedException(result.reason());
		}
		payment.cancel(amount);
		paymentHistoryRepository.save(
				PaymentHistory.of(payment, PaymentEvent.CANCELED, fromStatus, amount, result));
		return payment;
	}

}
