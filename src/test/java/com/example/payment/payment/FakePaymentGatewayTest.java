package com.example.payment.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FakePaymentGatewayTest {

	FakePaymentGateway gateway = new FakePaymentGateway();

	@Test
	void approvesAmountWithinLimit() {
		assertThat(gateway.approve("order-1", FakePaymentGateway.LIMIT).approved()).isTrue();
	}

	@Test
	void rejectsAmountOverLimit() {
		PaymentGatewayResult result = gateway.approve("order-1", FakePaymentGateway.LIMIT + 1);

		assertThat(result.approved()).isFalse();
		assertThat(result.reason()).isNotBlank();
	}

	@Test
	void cancelSucceeds() {
		assertThat(gateway.cancel("order-1", 1_000L, "req-1").approved()).isTrue();
	}

	@Test
	void issuesNewTransactionIdPerSuccess() {
		String approved = gateway.approve("order-1", 1_000L).transactionId();
		String canceled = gateway.cancel("order-1", 1_000L, "req-1").transactionId();

		assertThat(approved).isNotBlank();
		assertThat(canceled).isNotBlank().isNotEqualTo(approved);
	}

	@Test
	void returnsSameResultForSameCancelRequestId() {
		PaymentGatewayResult first = gateway.cancel("order-1", 1_000L, "req-1");
		PaymentGatewayResult retried = gateway.cancel("order-1", 1_000L, "req-1");

		assertThat(retried.approved()).isTrue();
		assertThat(retried.transactionId()).isEqualTo(first.transactionId());
	}

	@Test
	void treatsDifferentCancelRequestIdsAsSeparateCancels() {
		String first = gateway.cancel("order-1", 1_000L, "req-1").transactionId();
		String second = gateway.cancel("order-1", 1_000L, "req-2").transactionId();

		assertThat(second).isNotEqualTo(first);
	}

	@Test
	void rejectsSameCancelRequestIdWithDifferentAmount() {
		gateway.cancel("order-1", 1_000L, "req-1");

		PaymentGatewayResult result = gateway.cancel("order-1", 2_000L, "req-1");

		assertThat(result.approved()).isFalse();
		assertThat(result.reason()).isNotBlank();
	}

}
