package com.example.payment.payment;

/** 외부 PG사 연동 경계. 실제 PG가 정해지면 이 인터페이스의 구현체만 교체한다. */
public interface PaymentGateway {

	PaymentGatewayResult approve(String orderId, long amount);

	/**
	 * 승인된 결제 금액 중 {@code amount}원을 취소한다.
	 * <p>
	 * {@code cancelRequestId}가 같은 요청은 PG가 같은 취소로 보고 다시 환불하지 않은 채 처음 결과를 돌려줘야 한다.
	 * PG 취소는 성공했는데 우리 DB 저장이 실패해 같은 요청을 재시도할 때 두 번 환불되지 않게 하기 위해서다.
	 */
	PaymentGatewayResult cancel(String orderId, long amount, String cancelRequestId);

}
