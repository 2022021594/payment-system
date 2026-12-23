-- 부분 취소: 결제별 누적 취소 금액과, 이력 한 건이 다룬 금액을 남긴다.
ALTER TABLE payment ADD COLUMN canceled_amount BIGINT NOT NULL DEFAULT 0;
-- 지금까지는 전액 취소만 있었다.
UPDATE payment SET canceled_amount = amount WHERE status = 'CANCELED';
ALTER TABLE payment ADD CONSTRAINT payment_canceled_amount_range
    CHECK (canceled_amount >= 0 AND canceled_amount <= amount);

ALTER TABLE payment_history ADD COLUMN amount BIGINT;
-- 기존 이력은 모두 결제 전액을 다뤘다.
UPDATE payment_history h SET amount = p.amount FROM payment p WHERE p.id = h.payment_id;
ALTER TABLE payment_history ALTER COLUMN amount SET NOT NULL;
ALTER TABLE payment_history ADD CONSTRAINT payment_history_amount_positive CHECK (amount > 0);
