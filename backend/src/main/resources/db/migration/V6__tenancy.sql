-- Businesses and isolation (DESIGN.md §5.4, §6.4). Every account and journal row belongs to one business; composite
-- foreign keys keep an entry, its lines, their accounts, an account's parent and a reversal's original in the same
-- business (R10); entry numbers count per business with no gaps (R9); and row-level security limits the application
-- role to the business set for the current transaction (A3).

CREATE TABLE business (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name              VARCHAR(100) NOT NULL,
    status            VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED')),
    next_entry_number BIGINT       NOT NULL DEFAULT 1 CHECK (next_entry_number >= 1),   -- R9
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

ALTER TABLE account       ADD COLUMN business_id BIGINT REFERENCES business(id);
ALTER TABLE journal_entry ADD COLUMN business_id BIGINT REFERENCES business(id);
ALTER TABLE journal_line  ADD COLUMN business_id BIGINT REFERENCES business(id);

-- Existing rows (the dev seed, or anything posted before businesses existed) move into one business. On an empty
-- database nothing is created. The V4 immutability triggers are switched off only around these UPDATEs.
DO $$
DECLARE
    v_business BIGINT;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM account) AND NOT EXISTS (SELECT 1 FROM journal_entry) THEN
        RETURN;
    END IF;

    INSERT INTO business (name, next_entry_number)
    SELECT 'Default Business', COALESCE(max(entry_number), 0) + 1 FROM journal_entry
    RETURNING id INTO v_business;

    UPDATE account SET business_id = v_business;

    ALTER TABLE journal_entry DISABLE TRIGGER journal_entry_immutable;
    ALTER TABLE journal_line  DISABLE TRIGGER journal_line_immutable;
    UPDATE journal_entry SET business_id = v_business;
    UPDATE journal_line  SET business_id = v_business;
    ALTER TABLE journal_entry ENABLE TRIGGER journal_entry_immutable;
    ALTER TABLE journal_line  ENABLE TRIGGER journal_line_immutable;
END;
$$;

ALTER TABLE account       ALTER COLUMN business_id SET NOT NULL;
ALTER TABLE journal_entry ALTER COLUMN business_id SET NOT NULL;
ALTER TABLE journal_line  ALTER COLUMN business_id SET NOT NULL;

-- account: codes are unique per business; a parent is in the same business (R10).
ALTER TABLE account
    DROP CONSTRAINT account_code_key,
    DROP CONSTRAINT account_parent_id_fkey,
    ADD CONSTRAINT account_business_code_key UNIQUE (business_id, code),
    ADD CONSTRAINT account_id_business_key UNIQUE (id, business_id),
    ADD CONSTRAINT account_parent_same_business
        FOREIGN KEY (parent_id, business_id) REFERENCES account (id, business_id);

-- journal_entry: numbers are per business (R9); a reversal is in the same business as its original (R10).
-- UNIQUE (reverses_entry_id) stays: an entry is reversed at most once (R8).
ALTER TABLE journal_entry ALTER COLUMN entry_number DROP DEFAULT;
DROP SEQUENCE journal_entry_number_seq;
ALTER TABLE journal_entry
    DROP CONSTRAINT journal_entry_entry_number_key,
    DROP CONSTRAINT journal_entry_reverses_entry_id_fkey,
    ADD CONSTRAINT journal_entry_business_number_key UNIQUE (business_id, entry_number),
    ADD CONSTRAINT journal_entry_id_business_key UNIQUE (id, business_id),
    ADD CONSTRAINT journal_entry_reversal_same_business
        FOREIGN KEY (reverses_entry_id, business_id) REFERENCES journal_entry (id, business_id);

DROP INDEX idx_journal_entry_date;
CREATE INDEX idx_journal_entry_business_date ON journal_entry (business_id, entry_date);

-- journal_line: business_id is copied from the entry so the database can check that the entry and the account are in
-- the same business as the line (R10). ON DELETE RESTRICT keeps R7.
ALTER TABLE journal_line
    DROP CONSTRAINT journal_line_entry_id_fkey,
    DROP CONSTRAINT journal_line_account_id_fkey,
    ADD CONSTRAINT journal_line_entry_same_business
        FOREIGN KEY (entry_id, business_id) REFERENCES journal_entry (id, business_id) ON DELETE RESTRICT,
    ADD CONSTRAINT journal_line_account_same_business
        FOREIGN KEY (account_id, business_id) REFERENCES account (id, business_id) ON DELETE RESTRICT;

-- R9: the database assigns entry numbers from the business's counter, ignoring any value supplied. The row lock on
-- the business serializes postings within one business, and a rolled-back posting rolls its number back too, so
-- numbers have no gaps.
CREATE FUNCTION journal_entry_assign_number() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE business
       SET next_entry_number = next_entry_number + 1
     WHERE id = NEW.business_id
    RETURNING next_entry_number - 1 INTO NEW.entry_number;
    RETURN NEW;
END;
$$;

CREATE TRIGGER journal_entry_assign_number
    BEFORE INSERT ON journal_entry
    FOR EACH ROW EXECUTE FUNCTION journal_entry_assign_number();

-- A3: row-level security. The application connects as the migration owner but switches to ledger_app on every pooled
-- connection (SET ROLE), so policies apply to it; the owner, which runs Flyway, is not subject to them.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ledger_app') THEN
        CREATE ROLE ledger_app NOLOGIN;
    END IF;
END;
$$;
GRANT ledger_app TO CURRENT_USER;

-- No DELETE: nothing in the application deletes rows.
GRANT USAGE ON SCHEMA public TO ledger_app;
GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA public TO ledger_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ledger_app;
REVOKE ALL ON ${flyway:table} FROM ledger_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE ON TABLES TO ledger_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO ledger_app;

-- The business for the current transaction, set with set_config('app.business_id', id, true). NULL when unset, so a
-- session that never set it sees no rows and can insert none.
CREATE FUNCTION current_business_id() RETURNS BIGINT
LANGUAGE sql STABLE AS $$
    SELECT NULLIF(current_setting('app.business_id', true), '')::BIGINT
$$;

ALTER TABLE account       ENABLE ROW LEVEL SECURITY;
ALTER TABLE journal_entry ENABLE ROW LEVEL SECURITY;
ALTER TABLE journal_line  ENABLE ROW LEVEL SECURITY;

CREATE POLICY business_isolation ON account
    USING (business_id = current_business_id()) WITH CHECK (business_id = current_business_id());
CREATE POLICY business_isolation ON journal_entry
    USING (business_id = current_business_id()) WITH CHECK (business_id = current_business_id());
CREATE POLICY business_isolation ON journal_line
    USING (business_id = current_business_id()) WITH CHECK (business_id = current_business_id());
