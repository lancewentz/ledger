-- Usage statistics for system admins (DESIGN.md §6.8). Two things: when each user last logged in, and how much each
-- business posts. Only counts and timestamps leave the database here, never amounts, accounts or descriptions.

-- Set on every successful login (password or Google, including accepting an invitation). Overwritten, never a history.
-- NULL until the user's first login, so users who existed before V12 show as "never" until they log in again.
ALTER TABLE app_user ADD COLUMN last_login_at TIMESTAMPTZ;

-- business_activity() groups every business's entries by business and creation time.
CREATE INDEX idx_journal_entry_business_created ON journal_entry (business_id, created_at);

-- Entries per business: posted at or after p_since, in total, and the time of the latest. Businesses with no entries
-- have no row. Row-level security (V6) shows ledger_app only the business in scope, so system-admin code (which has no
-- business in scope) can't count across businesses itself. SECURITY DEFINER runs this as the owner, which RLS does not
-- apply to; the fixed search_path stops a caller from substituting its own objects. It returns aggregates only.
CREATE FUNCTION business_activity(p_since TIMESTAMPTZ)
RETURNS TABLE (business_id BIGINT, entries_since BIGINT, total_entries BIGINT, last_posted_at TIMESTAMPTZ)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = public, pg_temp AS $$
    SELECT e.business_id,
           count(*) FILTER (WHERE e.created_at >= p_since),
           count(*),
           max(e.created_at)
      FROM journal_entry e
     GROUP BY e.business_id
$$;

-- Functions are executable by PUBLIC by default; only the application role may call this one.
REVOKE ALL ON FUNCTION business_activity(TIMESTAMPTZ) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION business_activity(TIMESTAMPTZ) TO ledger_app;
