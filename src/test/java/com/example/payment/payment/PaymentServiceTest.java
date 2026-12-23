package com.example.payment.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

	@Mock
	PaymentRepository repository;

	@Mock
	PaymentHistoryRepository historyRepository;

	@Mock
	PaymentGateway gateway;

	@InjectMocks
	PaymentService service;

	@Test
	void createsReadyPaymentInKrw() {
		when(repository.findByOrderId("order-1")).thenReturn(Optional.empty());
		when(repository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

		Payment payment = service.create("order-1", 15_000L);

		assertThat(payment.getOrderId()).isEqualTo("order-1");
		assertThat(payment.getAmount()).isEqualTo(15_000L);
		assertThat(payment.getCurrency()).isEqualTo("KRW");
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.READY);
	}

	@Test
	void rejectsExistingOrderId() {
		when(repository.findByOrderId("order-1")).thenReturn(Optional.of(new Payment("order-1", 1_000L)));

		assertThatThrownBy(() -> service.create("order-1", 2_000L)).isInstanceOf(DuplicateOrderException.class);
		verify(repository, never()).saveAndFlush(any());
	}

	@Test
	void convertsUniqueConstraintViolationToDuplicate() {
		when(repository.findByOrderId("order-1")).thenReturn(Optional.empty());
		when(repository.saveAndFlush(any(Payment.class))).thenThrow(new DataIntegrityViolationException("unique"));

		assertThatThrownBy(() -> service.create("order-1", 1_000L)).isInstanceOf(DuplicateOrderException.class);
	}

	@Test
	void getsPaymentById() {
		Payment payment = new Payment("order-1", 1_000L);
		when(repository.findById(1L)).thenReturn(Optional.of(payment));

		assertThat(service.getById(1L)).isSameAs(payment);
	}

	@Test
	void throwsWhenPaymentIdNotFound() {
		when(repository.findById(1L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.getById(1L)).isInstanceOf(PaymentNotFoundException.class);
	}

	@Test
	void getsPaymentByOrderId() {
		Payment payment = new Payment("order-1", 1_000L);
		when(repository.findByOrderId("order-1")).thenReturn(Optional.of(payment));

		assertThat(service.getByOrderId("order-1")).isSameAs(payment);
	}

	@Test
	void throwsWhenOrderIdNotFound() {
		when(repository.findByOrderId("order-1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.getByOrderId("order-1")).isInstanceOf(PaymentNotFoundException.class);
	}

	@Test
	void approvesReadyPayment() {
		Payment payment = new Payment("order-1", 1_000L);
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
		when(gateway.approve("order-1", 1_000L)).thenReturn(PaymentGatewayResult.success("tx-1"));

		assertThat(service.approve(1L).getStatus()).isEqualTo(PaymentStatus.APPROVED);
	}

	@Test
	void marksPaymentFailedWhenGatewayRejects() {
		Payment payment = new Payment("order-1", 1_000L);
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
		when(gateway.approve("order-1", 1_000L)).thenReturn(PaymentGatewayResult.rejected("한도 초과"));

		assertThat(service.approve(1L).getStatus()).isEqualTo(PaymentStatus.FAILED);
	}

	@Test
	void doesNotCallGatewayForNonReadyPayment() {
		Payment payment = new Payment("order-1", 1_000L);
		payment.approve();
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));

		assertThatThrownBy(() -> service.approve(1L)).isInstanceOf(InvalidPaymentStateException.class);
		verify(gateway, never()).approve(any(), anyLong());
	}

	@Test
	void throwsWhenApprovingUnknownPayment() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.approve(1L)).isInstanceOf(PaymentNotFoundException.class);
	}

	private Payment approvedPayment() {
		Payment payment = new Payment("order-1", 1_000L);
		payment.approve();
		return payment;
	}

	@Test
	void cancelsApprovedPayment() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(approvedPayment()));
		when(gateway.cancel(eq("order-1"), eq(1_000L), anyString())).thenReturn(PaymentGatewayResult.success("tx-1"));

		assertThat(service.cancel(1L).getStatus()).isEqualTo(PaymentStatus.CANCELED);
	}

	@Test
	void keepsStatusWhenGatewayRejectsCancel() {
		Payment payment = approvedPayment();
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
		when(gateway.cancel(eq("order-1"), eq(1_000L), anyString())).thenReturn(PaymentGatewayResult.rejected("취소 불가"));

		assertThatThrownBy(() -> service.cancel(1L)).isInstanceOf(PaymentCancelRejectedException.class);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
	}

	@Test
	void rejectsCancelOfAlreadyCanceledPayment() {
		Payment payment = approvedPayment();
		payment.cancel(1_000L);
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));

		assertThatThrownBy(() -> service.cancel(1L)).isInstanceOf(InvalidPaymentStateException.class);
		verify(gateway, never()).cancel(any(), anyLong(), any());
	}

	@Test
	void rejectsCancelOfNotApprovedPayment() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(new Payment("order-1", 1_000L)));

		assertThatThrownBy(() -> service.cancel(1L)).isInstanceOf(InvalidPaymentStateException.class);
		verify(gateway, never()).cancel(any(), anyLong(), any());
	}

	@Test
	void throwsWhenCancelingUnknownPayment() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.cancel(1L)).isInstanceOf(PaymentNotFoundException.class);
	}

	@Test
	void partiallyCancelsWithRequestedAmount() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(approvedPayment()));
		when(gateway.cancel(eq("order-1"), eq(400L), anyString())).thenReturn(PaymentGatewayResult.success("tx-1"));

		Payment payment = service.cancel(1L, 400L);

		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_CANCELED);
		assertThat(payment.getCanceledAmount()).isEqualTo(400L);
	}

	@Test
	void cancelWithoutAmountCancelsOnlyRemaining() {
		Payment payment = approvedPayment();
		payment.cancel(400L);
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
		when(gateway.cancel(eq("order-1"), eq(600L), anyString())).thenReturn(PaymentGatewayResult.success("tx-2"));

		assertThat(service.cancel(1L).getStatus()).isEqualTo(PaymentStatus.CANCELED);
	}

	@Test
	void doesNotCallGatewayWhenAmountExceedsRemaining() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(approvedPayment()));

		assertThatThrownBy(() -> service.cancel(1L, 1_001L)).isInstanceOf(CancelAmountExceededException.class);
		verify(gateway, never()).cancel(any(), anyLong(), any());
	}

	@Test
	void cancelsAllWhenAmountEqualsRemaining() {
		Payment payment = approvedPayment();
		payment.cancel(400L);
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
		when(gateway.cancel(eq("order-1"), eq(600L), anyString())).thenReturn(PaymentGatewayResult.success("tx-2"));

		Payment canceled = service.cancel(1L, 600L);

		assertThat(canceled.getStatus()).isEqualTo(PaymentStatus.CANCELED);
		assertThat(canceled.getCanceledAmount()).isEqualTo(1_000L);
	}

	@Test
	void passesCancelRequestIdToGateway() {
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(approvedPayment()));
		when(gateway.cancel("order-1", 400L, "req-1")).thenReturn(PaymentGatewayResult.success("tx-1"));

		service.cancel(1L, 400L, "req-1");

		verify(gateway).cancel("order-1", 400L, "req-1");
	}

	@Test
	void generatesNewCancelRequestIdPerCallWithoutOne() {
		Payment payment = new Payment("order-1", 1_000L);
		payment.approve();
		when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
		when(gateway.cancel(eq("order-1"), eq(100L), anyString())).thenReturn(PaymentGatewayResult.success("tx"));
		ArgumentCaptor<String> requestIds = ArgumentCaptor.forClass(String.class);

		service.cancel(1L, 100L);
		service.cancel(1L, 100L);

		verify(gateway, times(2)).cancel(eq("order-1"), eq(100L), requestIds.capture());
		assertThat(requestIds.getAllValues()).doesNotContainNull().doesNotHaveDuplicates();
	}

}
