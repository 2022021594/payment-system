package com.example.payment.payment;

/** PG 승인·취소 요청 결과. 성공 시 {@code transactionId}에 PG 거래 ID가, 거절 시 {@code reason}에 사유가 담긴다. */
public record PaymentGatewayResult(boolean approved, String transactionId, String reason) {

	public static PaymentGatewayResult success(String transactionId) {
		return new PaymentGatewayResult(true, transactionId, null);
	}

	public static PaymentGatewayResult rejected(String reason) {
		return new PaymentGatewayResult(false, null, reason);
	}

}
