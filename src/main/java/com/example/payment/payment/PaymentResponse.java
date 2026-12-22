package com.example.payment.payment;

import java.time.OffsetDateTime;

public record PaymentResponse(
		Long id,
		String orderId,
		long amount,
		String currency,
		PaymentStatus status,
		OffsetDateTime createdAt,
		// 이 필드가 생기기 전에 저장한 멱등성 응답에는 값이 없으므로 박싱 타입을 쓴다.
		Long canceledAmount) {

	public static PaymentResponse from(Payment payment) {
		return new PaymentResponse(payment.getId(), payment.getOrderId(), payment.getAmount(),
				payment.getCurrency(), payment.getStatus(), payment.getCreatedAt(),
				payment.getCanceledAmount());
	}

}
