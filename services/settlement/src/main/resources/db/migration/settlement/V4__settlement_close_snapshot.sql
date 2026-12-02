ALTER TABLE settlement.settlements ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE settlement.settlement_closed_expenses (
    settlement_id   UUID            NOT NULL REFERENCES settlement.settlements (id),
    expense_id      UUID            NOT NULL,
    category        VARCHAR(30)     NOT NULL,
    amount          DECIMAL(10,2)   NOT NULL,
    currency        CHAR(3)         NOT NULL,
    expense_date    DATE,
    CONSTRAINT pk_settlement_closed_expenses PRIMARY KEY (settlement_id, expense_id)
);
