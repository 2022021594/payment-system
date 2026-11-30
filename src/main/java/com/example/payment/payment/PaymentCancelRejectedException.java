package com.example.payment.payment;

import com.example.payment.idempotency.CommittedFailureException;

/** 거절 이력을 남겨야 하므로 트랜잭션을 롤백하지 않는다. */
public class PaymentCancelRejectedException extends CommittedFailureException {

	public PaymentCancelRejectedException(String reason) {
		super("PG사가 결제 취소를 거절했습니다: " + reason);
	}

}
