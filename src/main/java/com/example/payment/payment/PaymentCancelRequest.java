package com.example.payment.payment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 부분 취소 입력. 본문 없이 요청하면 잔액 전부를 취소하므로, 본문을 보낼 때는 amount가 필수다.
 * 필드 이름을 잘못 보낸 요청이 전액 취소로 처리되지 않게 하기 위해서다.
 */
public record PaymentCancelRequest(@NotNull @Positive Long amount) {
}
