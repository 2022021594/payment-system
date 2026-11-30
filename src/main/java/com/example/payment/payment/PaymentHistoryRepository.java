package com.example.payment.payment;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentHistoryRepository extends JpaRepository<PaymentHistory, Long> {

	List<PaymentHistory> findByPaymentIdOrderByIdAsc(Long paymentId);

}
