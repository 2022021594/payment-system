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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

@Entity
@Table(name = "payment")
public class Payment {

	public static final String CURRENCY_KRW = "KRW";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "order_id", nullable = false, unique = true, length = 64)
	private String orderId;

	@Column(nullable = false)
	private long amount;

	@Column(nullable = false, length = 3)
	private String currency;

	/** 지금까지 취소한 금액의 합. */
	@Column(name = "canceled_amount", nullable = false)
	private long canceledAmount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private PaymentStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	protected Payment() {
	}

	public Payment(String orderId, long amount) {
		this.orderId = orderId;
		this.amount = amount;
		this.currency = CURRENCY_KRW;
		this.status = PaymentStatus.READY;
	}

	@PrePersist
	void onCreate() {
		this.createdAt = OffsetDateTime.now();
		this.updatedAt = this.createdAt;
	}

	@PreUpdate
	void onUpdate() {
		this.updatedAt = OffsetDateTime.now();
	}

	public void approve() {
		transitionTo(PaymentStatus.APPROVED, PaymentStatus.READY);
	}

	public void fail() {
		transitionTo(PaymentStatus.FAILED, PaymentStatus.READY);
	}

	/**
	 * {@code cancelAmount}원을 취소한다. 잔액이 남으면 PARTIALLY_CANCELED, 모두 취소되면 CANCELED가 된다.
	 */
	public void cancel(long cancelAmount) {
		validateCancel(cancelAmount);
		this.canceledAmount += cancelAmount;
		this.status = this.canceledAmount == this.amount ? PaymentStatus.CANCELED : PaymentStatus.PARTIALLY_CANCELED;
	}

	/** 상태를 바꾸지 않고 취소할 수 있는지만 확인한다. PG를 호출하기 전에 쓴다. */
	public void validateCancel(long cancelAmount) {
		validateCancelable();
		if (cancelAmount <= 0) {
			throw new IllegalArgumentException("취소 금액은 0보다 커야 합니다: " + cancelAmount);
		}
		if (cancelAmount > getCancelableAmount()) {
			throw new CancelAmountExceededException(cancelAmount, getCancelableAmount());
		}
	}

	public void validateCancelable() {
		if (this.status != PaymentStatus.APPROVED && this.status != PaymentStatus.PARTIALLY_CANCELED) {
			throw new InvalidPaymentStateException(this.status, PaymentStatus.CANCELED);
		}
	}

	/** 아직 취소하지 않은 금액. */
	public long getCancelableAmount() {
		return amount - canceledAmount;
	}

	private void transitionTo(PaymentStatus target, PaymentStatus required) {
		if (this.status != required) {
			throw new InvalidPaymentStateException(this.status, target);
		}
		this.status = target;
	}

	public Long getId() {
		return id;
	}

	public String getOrderId() {
		return orderId;
	}

	public long getAmount() {
		return amount;
	}

	public long getCanceledAmount() {
		return canceledAmount;
	}

	public String getCurrency() {
		return currency;
	}

	public PaymentStatus getStatus() {
		return status;
	}

	public OffsetDateTime getCreatedAt() {
		return createdAt;
	}

	public OffsetDateTime getUpdatedAt() {
		return updatedAt;
	}

}
