package com.example.payment.payment;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/** 결제에 일어난 일 한 건. 추가만 하고 수정하지 않는다. */
@Entity
@Table(name = "payment_history")
public class PaymentHistory {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "payment_id", nullable = false, updatable = false)
	private Long paymentId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 30)
	private PaymentEvent event;

	/** 생성 이력에는 이전 상태가 없다. */
	@Enumerated(EnumType.STRING)
	@Column(name = "from_status", updatable = false, length = 20)
	private PaymentStatus fromStatus;

	@Enumerated(EnumType.STRING)
	@Column(name = "to_status", nullable = false, updatable = false, length = 20)
	private PaymentStatus toStatus;

	/** 이 이력이 다룬 금액. 취소 이력은 이번에 요청한 취소 금액이다. */
	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(name = "pg_transaction_id", updatable = false, length = 100)
	private String pgTransactionId;

	@Column(updatable = false, columnDefinition = "text")
	private String reason;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	protected PaymentHistory() {
	}

	private PaymentHistory(Payment payment, PaymentEvent event, PaymentStatus fromStatus, long amount,
			String pgTransactionId, String reason) {
		this.paymentId = payment.getId();
		this.event = event;
		this.fromStatus = fromStatus;
		this.toStatus = payment.getStatus();
		this.amount = amount;
		this.pgTransactionId = pgTransactionId;
		this.reason = reason;
	}

	public static PaymentHistory created(Payment payment) {
		return new PaymentHistory(payment, PaymentEvent.CREATED, null, payment.getAmount(), null, null);
	}

	/**
	 * PG 호출 결과를 기록한다. 상태 변경을 마친 {@code payment}를 넘겨야 {@code toStatus}가 맞게 남는다.
	 */
	public static PaymentHistory of(Payment payment, PaymentEvent event, PaymentStatus fromStatus,
			long amount, PaymentGatewayResult result) {
		return new PaymentHistory(payment, event, fromStatus, amount, result.transactionId(), result.reason());
	}

	@PrePersist
	void onCreate() {
		this.createdAt = OffsetDateTime.now();
	}

	public Long getId() {
		return id;
	}

	public Long getPaymentId() {
		return paymentId;
	}

	public PaymentEvent getEvent() {
		return event;
	}

	public PaymentStatus getFromStatus() {
		return fromStatus;
	}

	public PaymentStatus getToStatus() {
		return toStatus;
	}

	public long getAmount() {
		return amount;
	}

	public String getPgTransactionId() {
		return pgTransactionId;
	}

	public String getReason() {
		return reason;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

}
