package com.example.payment.payment;

public class CancelAmountExceededException extends RuntimeException {

	public CancelAmountExceededException(long requested, long cancelable) {
		super("취소 금액(" + requested + "원)이 취소 가능 금액(" + cancelable + "원)을 넘습니다.");
	}

}
