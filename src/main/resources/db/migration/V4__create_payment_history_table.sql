-- 결제 상태 변경 이력. PG 거래 ID와 거절 사유를 함께 남긴다.
CREATE TABLE payment_history (
    id                BIGSERIAL    PRIMARY KEY,
    payment_id        BIGINT       NOT NULL REFERENCES payment (id),
    event             VARCHAR(30)  NOT NULL,
    from_status       VARCHAR(20),
    to_status         VARCHAR(20)  NOT NULL,
    pg_transaction_id VARCHAR(100),
    reason            TEXT,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_payment_history_payment_id ON payment_history (payment_id);
