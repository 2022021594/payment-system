package com.example.payment.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PaymentTest {

	private Payment ready() {
		return new Payment("order-1", 1_000L);
	}

	private Payment approved() {
		Payment payment = ready();
		payment.approve();
		return payment;
	}

	@Test
	void readyCanBeApproved() {
		Payment payment = ready();
		payment.approve();
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
	}

	@Test
	void readyCanFail() {
		Payment payment = ready();
		payment.fail();
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
	}

	@Test
	void approvedCanBeCanceled() {
		Payment payment = approved();
		payment.cancel(1_000L);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELED);
	}

	@Test
	void approvedCannotBeApprovedOrFailedAgain() {
		Payment payment = approved();
		assertThatThrownBy(payment::approve).isInstanceOf(InvalidPaymentStateException.class);
		assertThatThrownBy(payment::fail).isInstanceOf(InvalidPaymentStateException.class);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
	}

	@Test
	void readyCannotBeCanceled() {
		assertThatThrownBy(() -> ready().cancel(1_000L)).isInstanceOf(InvalidPaymentStateException.class);
	}

	@Test
	void failedAndCanceledAreTerminal() {
		Payment failed = ready();
		failed.fail();
		assertThatThrownBy(failed::approve).isInstanceOf(InvalidPaymentStateException.class);
		assertThatThrownBy(() -> failed.cancel(1_000L)).isInstanceOf(InvalidPaymentStateException.class);

		Payment canceled = approved();
		canceled.cancel(1_000L);
		assertThatThrownBy(canceled::approve).isInstanceOf(InvalidPaymentStateException.class);
		assertThatThrownBy(() -> canceled.cancel(1_000L)).isInstanceOf(InvalidPaymentStateException.class);
	}

	@Test
	void partialCancelsAccumulateUntilFullyCanceled() {
		Payment payment = approved();

		payment.cancel(300L);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_CANCELED);
		assertThat(payment.getCanceledAmount()).isEqualTo(300L);
		assertThat(payment.getCancelableAmount()).isEqualTo(700L);

		payment.cancel(700L);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELED);
		assertThat(payment.getCancelableAmount()).isZero();
	}

	@Test
	void cannotCancelMoreThanRemaining() {
		Payment payment = approved();
		payment.cancel(300L);

		assertThatThrownBy(() -> payment.cancel(701L)).isInstanceOf(CancelAmountExceededException.class);
		assertThat(payment.getCanceledAmount()).isEqualTo(300L);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_CANCELED);
	}

	@Test
	void cancelAmountMustBePositive() {
		assertThatThrownBy(() -> approved().cancel(0L)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> approved().cancel(-1L)).isInstanceOf(IllegalArgumentException.class);
	}

}
