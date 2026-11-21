-- Database-level integrity for journal entries (DESIGN.md §6.2). The service layer enforces the
-- same rules; these triggers are the last line of defense against buggy code and manual SQL.

-- R1 + R4: an entry has at least two lines and total debits = total credits.
CREATE FUNCTION assert_journal_entry_balanced(p_entry_id BIGINT) RETURNS void
LANGUAGE plpgsql AS $$
DECLARE
    v_lines   INTEGER;
    v_debits  NUMERIC(19,2);
    v_credits NUMERIC(19,2);
BEGIN
    SELECT count(*), coalesce(sum(debit), 0), coalesce(sum(credit), 0)
      INTO v_lines, v_debits, v_credits
      FROM journal_line
     WHERE entry_id = p_entry_id;

    IF v_lines < 2 THEN
        RAISE EXCEPTION 'Journal entry % has % line(s); at least 2 are required', p_entry_id, v_lines
            USING ERRCODE = 'check_violation', CONSTRAINT = 'journal_entry_min_lines';
    END IF;

    IF v_debits <> v_credits THEN
        RAISE EXCEPTION 'Journal entry % is not balanced: total debits % <> total credits %',
                        p_entry_id, v_debits, v_credits
            USING ERRCODE = 'check_violation', CONSTRAINT = 'journal_entry_balanced';
    END IF;
END;
$$;

CREATE FUNCTION journal_line_check_entry_balanced() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM assert_journal_entry_balanced(NEW.entry_id);
    RETURN NULL;
END;
$$;

CREATE FUNCTION journal_entry_check_balanced() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM assert_journal_entry_balanced(NEW.id);
    RETURN NULL;
END;
$$;

-- Deferred to commit, so the header and all its lines can be inserted in one transaction first.
CREATE CONSTRAINT TRIGGER journal_line_balanced
    AFTER INSERT ON journal_line
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION journal_line_check_entry_balanced();

-- Same check from the header side: a trigger on journal_line alone never fires for an entry
-- committed with zero lines.
CREATE CONSTRAINT TRIGGER journal_entry_balanced
    AFTER INSERT ON journal_entry
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION journal_entry_check_balanced();

-- R5: posted entries and their lines are immutable. Corrections are made by reversal (§5.3).
CREATE FUNCTION reject_journal_modification() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% on % is not allowed: posted journal entries are immutable; post a reversing entry instead',
                    TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$;

CREATE TRIGGER journal_entry_immutable
    BEFORE UPDATE OR DELETE ON journal_entry
    FOR EACH ROW EXECUTE FUNCTION reject_journal_modification();

CREATE TRIGGER journal_line_immutable
    BEFORE UPDATE OR DELETE ON journal_line
    FOR EACH ROW EXECUTE FUNCTION reject_journal_modification();
