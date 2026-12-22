package com.example.payment.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.idempotency.IdempotencyRecordRepository;
import com.example.payment.idempotency.IdempotencyService;

/** 이력이 실제 트랜잭션의 커밋·롤백에 맞게 남는지 DB로 검증한다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PaymentHistoryTest {

	@Autowired
	PaymentService paymentService;

	@Autowired
	PaymentHistoryRepository historyRepository;

	@Autowired
	IdempotencyService idempotencyService;

	@Autowired
	IdempotencyRecordRepository idempotencyRecordRepository;

	@MockitoSpyBean
	PaymentGateway gateway;

	private Payment createReady(long amount) {
		return paymentService.create(UUID.randomUUID().toString(), amount);
	}

	private List<PaymentHistory> historyOf(Payment payment) {
		return historyRepository.findByPaymentIdOrderByIdAsc(payment.getId());
	}

	@Test
	void recordsCreateApproveAndCancelInOrder() {
		Payment payment = createReady(5_000L);
		paymentService.approve(payment.getId());
		paymentService.cancel(payment.getId());

		List<PaymentHistory> history = historyOf(payment);

		assertThat(history)
				.extracting(PaymentHistory::getEvent, PaymentHistory::getFromStatus, PaymentHistory::getToStatus)
				.containsExactly(
						tuple(PaymentEvent.CREATED, null, PaymentStatus.READY),
						tuple(PaymentEvent.APPROVED, PaymentStatus.READY, PaymentStatus.APPROVED),
						tuple(PaymentEvent.CANCELED, PaymentStatus.APPROVED, PaymentStatus.CANCELED));
		assertThat(history.get(0).getPgTransactionId()).isNull();
		assertThat(history.get(1).getPgTransactionId()).isNotBlank();
		assertThat(history.get(2).getPgTransactionId()).isNotBlank()
				.isNotEqualTo(history.get(1).getPgTransactionId());
		assertThat(history).allSatisfy(h -> assertThat(h.getCreatedAt()).isNotNull());
	}

	@Test
	void recordsReasonWhenApprovalIsRejected() {
		Payment payment = createReady(FakePaymentGateway.LIMIT + 1);

		paymentService.approve(payment.getId());

		PaymentHistory last = historyOf(payment).getLast();
		assertThat(last.getEvent()).isEqualTo(PaymentEvent.APPROVAL_REJECTED);
		assertThat(last.getToStatus()).isEqualTo(PaymentStatus.FAILED);
		assertThat(last.getReason()).isEqualTo("결제 한도를 초과했습니다.");
		assertThat(last.getPgTransactionId()).isNull();
	}

	@Test
	void keepsCancelRejectionHistoryEvenThoughRequestFails() {
		Payment payment = createReady(5_000L);
		paymentService.approve(payment.getId());
		doReturn(PaymentGatewayResult.rejected("취소 불가")).when(gateway).cancel(payment.getOrderId(), 5_000L);

		assertThatThrownBy(() -> paymentService.cancel(payment.getId()))
				.isInstanceOf(PaymentCancelRejectedException.class);

		PaymentHistory last = historyOf(payment).getLast();
		assertThat(last.getEvent()).isEqualTo(PaymentEvent.CANCEL_REJECTED);
		assertThat(last.getToStatus()).isEqualTo(PaymentStatus.APPROVED);
		assertThat(last.getReason()).isEqualTo("취소 불가");
		assertThat(paymentService.getById(payment.getId()).getStatus()).isEqualTo(PaymentStatus.APPROVED);
	}

	@Test
	void keepsCancelRejectionHistoryWithIdempotencyKeyWithoutStoringResponse() {
		Payment payment = createReady(5_000L);
		paymentService.approve(payment.getId());
		doReturn(PaymentGatewayResult.rejected("취소 불가")).when(gateway).cancel(payment.getOrderId(), 5_000L);
		String key = UUID.randomUUID().toString();

		assertThatThrownBy(() -> idempotencyService.execute(key, "cancel", PaymentResponse.class,
				() -> PaymentResponse.from(paymentService.cancel(payment.getId()))))
				.isInstanceOf(PaymentCancelRejectedException.class);

		assertThat(historyOf(payment).getLast().getEvent()).isEqualTo(PaymentEvent.CANCEL_REJECTED);
		assertThat(idempotencyRecordRepository.findByIdempotencyKey(key)).isEmpty();
	}

	@Test
	void leavesNoHistoryWhenGatewayCallFails() {
		Payment payment = createReady(5_000L);
		doThrow(new IllegalStateException("PG 통신 오류")).when(gateway).approve(payment.getOrderId(), 5_000L);

		assertThatThrownBy(() -> paymentService.approve(payment.getId())).isInstanceOf(IllegalStateException.class);

		assertThat(historyOf(payment)).extracting(PaymentHistory::getEvent).containsExactly(PaymentEvent.CREATED);
	}

	@Test
	void duplicateCreateAddsNoHistory() {
		Payment payment = createReady(5_000L);

		assertThatThrownBy(() -> paymentService.create(payment.getOrderId(), 5_000L))
				.isInstanceOf(DuplicateOrderException.class);

		assertThat(historyOf(payment)).hasSize(1);
	}

	@Test
	void recordsAmountOfEachPartialCancel() {
		Payment payment = createReady(5_000L);
		paymentService.approve(payment.getId());

		paymentService.cancel(payment.getId(), 2_000L);
		paymentService.cancel(payment.getId());

		assertThat(historyOf(payment))
				.extracting(PaymentHistory::getFromStatus, PaymentHistory::getToStatus, PaymentHistory::getAmount)
				.containsExactly(
						tuple(null, PaymentStatus.READY, 5_000L),
						tuple(PaymentStatus.READY, PaymentStatus.APPROVED, 5_000L),
						tuple(PaymentStatus.APPROVED, PaymentStatus.PARTIALLY_CANCELED, 2_000L),
						tuple(PaymentStatus.PARTIALLY_CANCELED, PaymentStatus.CANCELED, 3_000L));
		assertThat(paymentService.getById(payment.getId()).getCanceledAmount()).isEqualTo(5_000L);
	}

	@Test
	void rejectedPartialCancelKeepsCanceledAmount() {
		Payment payment = createReady(5_000L);
		paymentService.approve(payment.getId());
		paymentService.cancel(payment.getId(), 2_000L);
		doReturn(PaymentGatewayResult.rejected("취소 불가")).when(gateway).cancel(payment.getOrderId(), 1_000L);

		assertThatThrownBy(() -> paymentService.cancel(payment.getId(), 1_000L))
				.isInstanceOf(PaymentCancelRejectedException.class);

		PaymentHistory last = historyOf(payment).getLast();
		assertThat(last.getEvent()).isEqualTo(PaymentEvent.CANCEL_REJECTED);
		assertThat(last.getToStatus()).isEqualTo(PaymentStatus.PARTIALLY_CANCELED);
		assertThat(last.getAmount()).isEqualTo(1_000L);
		assertThat(paymentService.getById(payment.getId()).getCanceledAmount()).isEqualTo(2_000L);
	}

}
