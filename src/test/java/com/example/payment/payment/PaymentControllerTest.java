package com.example.payment.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.example.payment.idempotency.IdempotencyKeyReuseException;
import com.example.payment.idempotency.IdempotencyService;

@WebMvcTest(PaymentController.class)
class PaymentControllerTest {

	@Autowired
	MockMvc mockMvc;

	@MockitoBean
	PaymentService paymentService;

	@MockitoBean
	IdempotencyService idempotencyService;

	private ResultActions postJson(String body) throws Exception {
		return mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions postJson(String body, String idempotencyKey) throws Exception {
		return mockMvc.perform(post("/payments").contentType(MediaType.APPLICATION_JSON)
				.header("Idempotency-Key", idempotencyKey).content(body));
	}

	@Test
	void createsPayment() throws Exception {
		when(paymentService.create("order-1", 15_000L)).thenReturn(new Payment("order-1", 15_000L));

		postJson("""
				{"orderId": "order-1", "amount": 15000}
				""")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.orderId").value("order-1"))
				.andExpect(jsonPath("$.amount").value(15000))
				.andExpect(jsonPath("$.currency").value("KRW"))
				.andExpect(jsonPath("$.status").value("READY"));
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"amount\": 1000}",
			"{\"orderId\": \"\", \"amount\": 1000}",
			"{\"orderId\": \"   \", \"amount\": 1000}",
			"{\"orderId\": \"order-1\"}",
			"{\"orderId\": \"order-1\", \"amount\": 0}",
			"{\"orderId\": \"order-1\", \"amount\": -100}"
	})
	void rejectsInvalidInput(String body) throws Exception {
		postJson(body)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors").isMap());
		verify(paymentService, never()).create(anyString(), anyLong());
	}

	@Test
	void rejectsTooLongOrderId() throws Exception {
		postJson("{\"orderId\": \"" + "a".repeat(65) + "\", \"amount\": 1000}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.orderId").exists());
	}

	@Test
	void rejectsMalformedJson() throws Exception {
		postJson("{not json").andExpect(status().isBadRequest());
	}

	@Test
	void returnsConflictForDuplicateOrder() throws Exception {
		when(paymentService.create(eq("order-1"), anyLong())).thenThrow(new DuplicateOrderException("order-1"));

		postJson("{\"orderId\": \"order-1\", \"amount\": 1000}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409));
	}

	@Test
	void getsPaymentById() throws Exception {
		when(paymentService.getById(1L)).thenReturn(new Payment("order-1", 15_000L));

		mockMvc.perform(get("/payments/1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.orderId").value("order-1"))
				.andExpect(jsonPath("$.amount").value(15000))
				.andExpect(jsonPath("$.status").value("READY"));
	}

	@Test
	void returnsNotFoundForUnknownId() throws Exception {
		when(paymentService.getById(99L)).thenThrow(new PaymentNotFoundException(99L));

		mockMvc.perform(get("/payments/99"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404));
	}

	@Test
	void getsPaymentByOrderId() throws Exception {
		when(paymentService.getByOrderId("order-1")).thenReturn(new Payment("order-1", 15_000L));

		mockMvc.perform(get("/payments").param("orderId", "order-1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.orderId").value("order-1"));
	}

	@Test
	void returnsNotFoundForUnknownOrderId() throws Exception {
		when(paymentService.getByOrderId("nope")).thenThrow(new PaymentNotFoundException("nope"));

		mockMvc.perform(get("/payments").param("orderId", "nope"))
				.andExpect(status().isNotFound());
	}

	@Test
	void rejectsNonNumericId() throws Exception {
		mockMvc.perform(get("/payments/abc")).andExpect(status().isBadRequest());
	}

	@Test
	void approvesPayment() throws Exception {
		Payment payment = new Payment("order-1", 15_000L);
		payment.approve();
		when(paymentService.approve(1L)).thenReturn(payment);

		mockMvc.perform(post("/payments/1/approve"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("APPROVED"));
	}

	@Test
	void returnsConflictWhenApprovingInvalidState() throws Exception {
		when(paymentService.approve(1L))
				.thenThrow(new InvalidPaymentStateException(PaymentStatus.APPROVED, PaymentStatus.APPROVED));

		mockMvc.perform(post("/payments/1/approve"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409));
	}

	@Test
	void returnsNotFoundWhenApprovingUnknownPayment() throws Exception {
		when(paymentService.approve(99L)).thenThrow(new PaymentNotFoundException(99L));

		mockMvc.perform(post("/payments/99/approve")).andExpect(status().isNotFound());
	}

	@Test
	void cancelsPayment() throws Exception {
		Payment payment = new Payment("order-1", 15_000L);
		payment.approve();
		payment.cancel(15_000L);
		when(paymentService.cancel(eq(1L), anyString())).thenReturn(payment);

		mockMvc.perform(post("/payments/1/cancel"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELED"));
	}

	@Test
	void returnsUnprocessableWhenGatewayRejectsCancel() throws Exception {
		when(paymentService.cancel(eq(1L), anyString())).thenThrow(new PaymentCancelRejectedException("취소 불가"));

		mockMvc.perform(post("/payments/1/cancel"))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.status").value(422));
	}

	@Test
	void returnsConflictWhenCancelingAlreadyCanceledPayment() throws Exception {
		when(paymentService.cancel(eq(1L), anyString()))
				.thenThrow(new InvalidPaymentStateException(PaymentStatus.CANCELED, PaymentStatus.CANCELED));

		mockMvc.perform(post("/payments/1/cancel"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409));
	}

	@Test
	void returnsNotFoundWhenCancelingUnknownPayment() throws Exception {
		when(paymentService.cancel(eq(99L), anyString())).thenThrow(new PaymentNotFoundException(99L));

		mockMvc.perform(post("/payments/99/cancel")).andExpect(status().isNotFound());
	}

	@Test
	void skipsIdempotencyWhenHeaderIsAbsent() throws Exception {
		when(paymentService.approve(1L)).thenReturn(new Payment("order-1", 1_000L));

		mockMvc.perform(post("/payments/1/approve")).andExpect(status().isOk());

		verifyNoInteractions(idempotencyService);
	}

	@Test
	void delegatesToIdempotencyServiceWhenHeaderIsPresent() throws Exception {
		when(idempotencyService.execute(eq("key-1"), eq("POST /payments/1/approve"), eq(PaymentResponse.class), any()))
				.thenReturn(new PaymentResponse(1L, "order-1", 1_000L, "KRW", PaymentStatus.APPROVED, null, 0L));

		mockMvc.perform(post("/payments/1/approve").header("Idempotency-Key", "key-1"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("APPROVED"));

		verify(paymentService, never()).approve(anyLong());
	}

	@Test
	void returnsUnprocessableWhenIdempotencyKeyIsReused() throws Exception {
		when(idempotencyService.execute(eq("key-1"), anyString(), eq(PaymentResponse.class), any()))
				.thenThrow(new IdempotencyKeyReuseException());

		postJson("{\"orderId\": \"order-1\", \"amount\": 1000}", "key-1")
				.andExpect(status().isUnprocessableContent());
	}

	private ResultActions cancelWith(String body) throws Exception {
		return mockMvc.perform(post("/payments/1/cancel").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	@Test
	void partiallyCancelsPayment() throws Exception {
		Payment payment = new Payment("order-1", 15_000L);
		payment.approve();
		payment.cancel(5_000L);
		when(paymentService.cancel(eq(1L), eq(5_000L), anyString())).thenReturn(payment);

		cancelWith("{\"amount\": 5000}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PARTIALLY_CANCELED"))
				.andExpect(jsonPath("$.canceledAmount").value(5000));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"amont\": 5000}", "{\"amount\": null}", "{\"amount\": 0}", "{\"amount\": -1}" })
	void rejectsCancelBodyWithoutPositiveAmount(String body) throws Exception {
		cancelWith(body).andExpect(status().isBadRequest());
		verifyNoInteractions(paymentService);
	}

	@Test
	void returnsUnprocessableWhenCancelAmountExceedsRemaining() throws Exception {
		when(paymentService.cancel(eq(1L), eq(5_000L), anyString())).thenThrow(new CancelAmountExceededException(5_000L, 1_000L));

		cancelWith("{\"amount\": 5000}")
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.status").value(422));
	}

	@Test
	void rejectsNullCancelBodyInsteadOfCancelingAll() throws Exception {
		cancelWith("null").andExpect(status().isBadRequest());
		verifyNoInteractions(paymentService);
	}

	@ParameterizedTest
	@EnumSource(value = PaymentStatus.class, names = { "READY", "FAILED", "CANCELED" })
	void returnsConflictWhenPartiallyCancelingNonCancelablePayment(PaymentStatus current) throws Exception {
		when(paymentService.cancel(eq(1L), eq(5_000L), anyString()))
				.thenThrow(new InvalidPaymentStateException(current, PaymentStatus.CANCELED));

		cancelWith("{\"amount\": 5000}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409));
	}

	@Test
	void derivesCancelRequestIdFromPaymentIdAndIdempotencyKey() throws Exception {
		Payment payment = new Payment("order-1", 15_000L);
		payment.approve();
		payment.cancel(5_000L);
		when(idempotencyService.execute(eq("key-1"), eq("POST /payments/1/cancel|5000"), eq(PaymentResponse.class),
				any()))
				.thenAnswer(invocation -> invocation.<Supplier<PaymentResponse>>getArgument(3).get());
		when(paymentService.cancel(1L, 5_000L, "cancel:1:key-1")).thenReturn(payment);

		mockMvc.perform(post("/payments/1/cancel").contentType(MediaType.APPLICATION_JSON)
				.header("Idempotency-Key", "key-1").content("{\"amount\": 5000}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.canceledAmount").value(5000));

		verify(paymentService).cancel(1L, 5_000L, "cancel:1:key-1");
	}

	@Test
	void usesNewCancelRequestIdPerRequestWithoutIdempotencyKey() throws Exception {
		Payment payment = new Payment("order-1", 15_000L);
		payment.approve();
		when(paymentService.cancel(eq(1L), anyString())).thenReturn(payment);
		ArgumentCaptor<String> requestIds = ArgumentCaptor.forClass(String.class);

		mockMvc.perform(post("/payments/1/cancel")).andExpect(status().isOk());
		mockMvc.perform(post("/payments/1/cancel")).andExpect(status().isOk());

		verify(paymentService, times(2)).cancel(eq(1L), requestIds.capture());
		assertThat(requestIds.getAllValues()).doesNotContainNull().doesNotHaveDuplicates();
	}

}
