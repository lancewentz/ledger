-- Fiscal year and year end (DESIGN.md §5.5, §6.5). Each business has a fiscal year-end month, an optional Retained
-- Earnings account (EQUITY, same business) and a lock date: entries dated on or before it are rejected (R11). The
-- year-end close is computed in reports, so nothing here posts or stores closing balances.

ALTER TABLE business
    ADD COLUMN fiscal_year_end_month        SMALLINT    NOT NULL DEFAULT 12
                                            CONSTRAINT business_fiscal_year_end_month_check
                                            CHECK (fiscal_year_end_month BETWEEN 1 AND 12),
    ADD COLUMN retained_earnings_account_id BIGINT,
    ADD COLUMN locked_through               DATE,
    ADD COLUMN locked_through_changed_at    TIMESTAMPTZ,
    ADD COLUMN locked_through_changed_by    BIGINT REFERENCES app_user(id),
    -- R10-style: the Retained Earnings account belongs to this business.
    ADD CONSTRAINT business_retained_earnings_same_business
        FOREIGN KEY (retained_earnings_account_id, id) REFERENCES account (id, business_id);

-- A business with an EQUITY account coded 3900 (the v1.0 chart's Retained Earnings) gets it as its Retained Earnings
-- account. An empty database changes nothing.
UPDATE business b
   SET retained_earnings_account_id = a.id
  FROM account a
 WHERE a.business_id = b.id AND a.code = '3900' AND a.type = 'EQUITY';

-- --- The Retained Earnings account is EQUITY (constraint retained_earnings_is_equity) ----------------------------------

-- SECURITY DEFINER with a fixed search_path: the check must see the account whatever row-level security shows the
-- caller. An account that doesn't exist is left to the foreign key. FOR SHARE conflicts with a concurrent UPDATE of the
-- account's type, so the two checks below can't both pass on stale data.
CREATE FUNCTION business_check_retained_earnings_is_equity() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    v_type VARCHAR(10);
BEGIN
    IF NEW.retained_earnings_account_id IS NOT NULL THEN
        SELECT type INTO v_type FROM account WHERE id = NEW.retained_earnings_account_id FOR SHARE;
        IF FOUND AND v_type <> 'EQUITY' THEN
            RAISE EXCEPTION 'Retained Earnings account % is %, not EQUITY', NEW.retained_earnings_account_id, v_type
                USING ERRCODE = 'check_violation', CONSTRAINT = 'retained_earnings_is_equity';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER business_retained_earnings_is_equity
    BEFORE INSERT OR UPDATE OF retained_earnings_account_id ON business
    FOR EACH ROW EXECUTE FUNCTION business_check_retained_earnings_is_equity();

CREATE FUNCTION account_check_retained_earnings_is_equity() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
BEGIN
    IF NEW.type <> 'EQUITY' AND EXISTS (SELECT 1 FROM business WHERE retained_earnings_account_id = NEW.id) THEN
        RAISE EXCEPTION 'Account % is a Retained Earnings account and must stay EQUITY', NEW.id
            USING ERRCODE = 'check_violation', CONSTRAINT = 'retained_earnings_is_equity';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER account_retained_earnings_is_equity
    BEFORE UPDATE OF type ON account
    FOR EACH ROW EXECUTE FUNCTION account_check_retained_earnings_is_equity();

-- --- R11: no entries on or before the lock date -----------------------------------------------------------------------

-- Replaces the V6 numbering function (R9). The statement that locks the business row to take the next number also
-- reads the lock date, so a posting and a lock-date change in one business are serialized: a posting can't commit
-- under a lock date set by a transaction that committed first. Keeping R11 here rather than in its own trigger means
-- trigger firing order (alphabetical) can't run the check before the row is locked. Reversals are entries too, so
-- they need a date after the lock date as well.
CREATE OR REPLACE FUNCTION journal_entry_assign_number() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_locked_through DATE;
BEGIN
    UPDATE business
       SET next_entry_number = next_entry_number + 1
     WHERE id = NEW.business_id
    RETURNING next_entry_number - 1, locked_through INTO NEW.entry_number, v_locked_through;

    IF v_locked_through IS NOT NULL AND NEW.entry_date <= v_locked_through THEN
        RAISE EXCEPTION 'Entry date % is on or before the lock date %', NEW.entry_date, v_locked_through
            USING ERRCODE = 'check_violation', CONSTRAINT = 'journal_entry_period_open';
    END IF;
    RETURN NEW;
END;
$$;
