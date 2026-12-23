-- 결제 상태와 누적 취소 금액이 항상 맞도록 DB에서도 막는다.
-- CANCELED는 전액, PARTIALLY_CANCELED는 일부(0원 초과, 결제 금액 미만), 나머지 상태는 0원이어야 한다.
-- V5 백필 결과(CANCELED = 결제 금액, 나머지 = 0)는 이 조건을 만족한다.
ALTER TABLE payment ADD CONSTRAINT payment_status_matches_canceled_amount CHECK (
    CASE status
        WHEN 'CANCELED' THEN canceled_amount = amount
        WHEN 'PARTIALLY_CANCELED' THEN canceled_amount > 0 AND canceled_amount < amount
        ELSE canceled_amount = 0
    END
);
