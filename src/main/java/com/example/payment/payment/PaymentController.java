package com.example.payment.payment;

import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.payment.idempotency.IdempotencyService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/payments")
public class PaymentController {

	static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

	private final PaymentService paymentService;

	private final IdempotencyService idempotencyService;

	public PaymentController(PaymentService paymentService, IdempotencyService idempotencyService) {
		this.paymentService = paymentService;
		this.idempotencyService = idempotencyService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PaymentResponse create(
			@RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@Valid @RequestBody PaymentCreateRequest request) {
		return idempotent(idempotencyKey, "POST /payments|" + request.orderId() + "|" + request.amount(),
				() -> PaymentResponse.from(paymentService.create(request.orderId(), request.amount())));
	}

	@GetMapping("/{id}")
	public PaymentResponse get(@PathVariable Long id) {
		return PaymentResponse.from(paymentService.getById(id));
	}

	@GetMapping(params = "orderId")
	public PaymentResponse getByOrderId(@RequestParam String orderId) {
		return PaymentResponse.from(paymentService.getByOrderId(orderId));
	}

	@PostMapping("/{id}/approve")
	public PaymentResponse approve(
			@RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@PathVariable Long id) {
		return idempotent(idempotencyKey, "POST /payments/" + id + "/approve",
				() -> PaymentResponse.from(paymentService.approve(id)));
	}

	/**
	 * 본문이 없으면 잔액 전부를, {@code {"amount": n}}이면 그 금액만 취소한다. 본문이 객체가 아니면
	 * {@link PaymentCancelRequestBodyAdvice}가 400으로 거절한다.
	 * <p>
	 * 멱등성 키가 있으면 그 키로 PG 취소 요청 ID를 만들어, 같은 키로 재시도한 취소가 PG에서 두 번 환불되지 않게 한다.
	 */
	@PostMapping("/{id}/cancel")
	public PaymentResponse cancel(
			@RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
			@PathVariable Long id,
			@Valid @RequestBody(required = false) PaymentCancelRequest request) {
		String cancelRequestId = idempotencyKey != null
				? scopedCancelRequestId(id, idempotencyKey)
				: PaymentService.newCancelRequestId();
		String fingerprint = "POST /payments/" + id + "/cancel";
		if (request == null) {
			return idempotent(idempotencyKey, fingerprint,
					() -> PaymentResponse.from(paymentService.cancel(id, cancelRequestId)));
		}
		return idempotent(idempotencyKey, fingerprint + "|" + request.amount(),
				() -> PaymentResponse.from(paymentService.cancel(id, request.amount(), cancelRequestId)));
	}

	/** 클라이언트가 정한 멱등성 키를 그대로 PG에 보내지 않고, 결제 ID와 묶어 이 결제의 취소로만 쓰이게 한다. */
	static String scopedCancelRequestId(Long paymentId, String idempotencyKey) {
		return "cancel:" + paymentId + ":" + idempotencyKey;
	}

	/** 멱등성 키가 있으면 한 번만 실행하고 응답을 재사용하며, 없으면 그대로 실행한다. */
	private PaymentResponse idempotent(String idempotencyKey, String fingerprint, Supplier<PaymentResponse> action) {
		if (idempotencyKey == null) {
			return action.get();
		}
		return idempotencyService.execute(idempotencyKey, fingerprint, PaymentResponse.class, action);
	}

}
