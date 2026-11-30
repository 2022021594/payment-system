package com.example.payment.idempotency;

/**
 * 요청은 실패로 응답하지만, 그때까지의 DB 변경(예: 거절 이력)은 커밋해야 하는 예외.
 * <p>
 * 트랜잭션에 {@code noRollbackFor}로 지정한다. 멱등성 키의 응답은 다른 예외와 마찬가지로 저장하지 않는다.
 */
public abstract class CommittedFailureException extends RuntimeException {

	protected CommittedFailureException(String message) {
		super(message);
	}

}
