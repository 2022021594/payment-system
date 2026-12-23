package com.example.payment.payment;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 실제 PG 연동 전까지 쓰는 가짜 구현체. 승인은 한도({@value #LIMIT}원)를 넘는 금액만 거절하고, 취소는 항상 성공한다.
 * <p>
 * 취소는 실제 PG처럼 취소 요청 ID로 중복을 막는다. 같은 ID로 다시 오면 새로 환불하지 않고 처음 결과를 돌려주고,
 * 같은 ID로 다른 주문이나 금액이 오면 거절한다. 기록은 메모리에만 두므로 재시작하면 사라진다.
 */
@Component
public class FakePaymentGateway implements PaymentGateway {

	static final long LIMIT = 10_000_000L;

	private final Map<String, CancelRecord> cancels = new ConcurrentHashMap<>();

	private record CancelRecord(String orderId, long amount, PaymentGatewayResult result) {
	}

	@Override
	public PaymentGatewayResult approve(String orderId, long amount) {
		if (amount > LIMIT) {
			return PaymentGatewayResult.rejected("결제 한도를 초과했습니다.");
		}
		return PaymentGatewayResult.success(newTransactionId());
	}

	@Override
	public PaymentGatewayResult cancel(String orderId, long amount, String cancelRequestId) {
		CancelRecord record = cancels.computeIfAbsent(cancelRequestId,
				id -> new CancelRecord(orderId, amount, PaymentGatewayResult.success(newTransactionId())));
		if (!record.orderId().equals(orderId) || record.amount() != amount) {
			return PaymentGatewayResult.rejected("같은 취소 요청 ID로 다른 취소를 요청했습니다.");
		}
		return record.result();
	}

	private static String newTransactionId() {
		return "fake-" + UUID.randomUUID();
	}

}
