CREATE TABLE account (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(20)  NOT NULL UNIQUE,      -- e.g. '1000'
    name            VARCHAR(100) NOT NULL,
    type            VARCHAR(10)  NOT NULL
                    CHECK (type IN ('ASSET','LIABILITY','EQUITY','REVENUE','EXPENSE')),
    parent_id       BIGINT REFERENCES account(id),     -- optional grouping
    description     VARCHAR(500),
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
