-- R9: entry numbers come from a sequence, so they are sequential and never reused.
CREATE SEQUENCE journal_entry_number_seq START 1;

CREATE TABLE journal_entry (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_number    BIGINT       NOT NULL UNIQUE DEFAULT nextval('journal_entry_number_seq'),
    entry_date      DATE         NOT NULL,
    description     VARCHAR(500) NOT NULL,
    reference       VARCHAR(100),                       -- check #, invoice #, etc.
    reverses_entry_id BIGINT UNIQUE REFERENCES journal_entry(id),  -- R8: reverse only once
    created_by      BIGINT       NOT NULL REFERENCES app_user(id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE journal_line (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_id        BIGINT        NOT NULL REFERENCES journal_entry(id) ON DELETE RESTRICT,
    line_number     SMALLINT      NOT NULL,
    account_id      BIGINT        NOT NULL REFERENCES account(id) ON DELETE RESTRICT,  -- R7
    -- R3: plain NUMERIC, not NUMERIC(19,2), because a typed column silently rounds 10.005 to 10.01 before any
    -- CHECK sees it. These CHECKs reject it instead: exactly 2 decimals, non-negative, at most 19 digits.
    debit           NUMERIC       NOT NULL DEFAULT 0.00
                    CHECK (scale(debit)  = 2 AND debit  >= 0 AND debit  < 1e17),
    credit          NUMERIC       NOT NULL DEFAULT 0.00
                    CHECK (scale(credit) = 2 AND credit >= 0 AND credit < 1e17),
    memo            VARCHAR(255),
    CONSTRAINT one_side_only CHECK (                                                     -- R2
        (debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0)
    ),
    UNIQUE (entry_id, line_number)
);

CREATE INDEX idx_journal_line_account ON journal_line(account_id);
CREATE INDEX idx_journal_entry_date   ON journal_entry(entry_date);
