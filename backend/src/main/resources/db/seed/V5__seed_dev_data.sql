-- Demo data (DESIGN.md §6.3). Loaded only under the `dev` Spring profile, which adds
-- classpath:db/seed to spring.flyway.locations (see application-dev.yml).

-- Demo user: demo / demo1234 (BCrypt, cost 10).
INSERT INTO app_user (username, password_hash, display_name)
VALUES ('demo', '$2a$10$vWXnZRj7fsf/sg9uvDz9iOgU/Ws/DP9cVW11QawdbmZqUmfQdg5Zm', 'Demo User');

INSERT INTO account (code, name, type) VALUES
    ('1000', 'Cash',                'ASSET'),
    ('1100', 'Accounts Receivable', 'ASSET'),
    ('1500', 'Equipment',           'ASSET'),
    ('2000', 'Accounts Payable',    'LIABILITY'),
    ('2100', 'Loan Payable',        'LIABILITY'),
    ('3000', 'Owner''s Capital',    'EQUITY'),
    ('3100', 'Owner''s Draws',      'EQUITY'),
    ('3900', 'Retained Earnings',   'EQUITY'),
    ('4000', 'Sales Revenue',       'REVENUE'),
    ('4100', 'Service Revenue',     'REVENUE'),
    ('5000', 'Rent Expense',        'EXPENSE'),
    ('5100', 'Utilities Expense',   'EXPENSE'),
    ('5200', 'Supplies Expense',    'EXPENSE'),
    ('5300', 'Wages Expense',       'EXPENSE');

-- Sample journal entries. Each statement inserts one header and its lines; the deferred balance
-- trigger checks them all when this migration's transaction commits.

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-01', 'Owner investment to start the business', NULL, id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '1000', 50000.00, 0.00, NULL),
                    (2, '3000', 0.00, 50000.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-02', 'Bank loan proceeds', 'LOAN-0042', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '1000', 20000.00, 0.00, NULL),
                    (2, '2100', 0.00, 20000.00, '5-year term loan')) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-03', 'Purchase of office equipment', 'PO-1001', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '1500', 12000.00, 0.00, 'Computers and furniture'),
                    (2, '1000', 0.00, 4000.00, 'Down payment'),
                    (3, '2000', 0.00, 8000.00, 'Balance due in 30 days')) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-05', 'October office rent', 'CHK 1001', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '5000', 1500.00, 0.00, NULL),
                    (2, '1000', 0.00, 1500.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-15', 'Consulting services billed to Acme Co.', 'INV 2026-001', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '1100', 6200.00, 0.00, NULL),
                    (2, '4100', 0.00, 6200.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-20', 'Cash sales for the week', NULL, id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '1000', 3450.75, 0.00, NULL),
                    (2, '4000', 0.00, 3450.75, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-25', 'Partial payment from Acme Co.', 'INV 2026-001', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '1000', 4000.00, 0.00, NULL),
                    (2, '1100', 0.00, 4000.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-10-31', 'October wages', 'PAYROLL 2026-10', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '5300', 5200.00, 0.00, NULL),
                    (2, '1000', 0.00, 5200.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-11-01', 'Payment toward equipment payable', 'CHK 1002', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '2000', 3000.00, 0.00, NULL),
                    (2, '1000', 0.00, 3000.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

-- A mistake, its reversal, and the corrected entry: shows the §5.3 correction workflow.
WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-11-03', 'October electric bill', 'CHK 1003', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '5200', 287.40, 0.00, NULL),
                    (2, '1000', 0.00, 287.40, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, reverses_entry_id, created_by)
    SELECT DATE '2026-11-04', 'Reversal: October electric bill (posted to Supplies by mistake)', 'CHK 1003',
           (SELECT id FROM journal_entry WHERE description = 'October electric bill'), id
      FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '5200', 0.00, 287.40, NULL),
                    (2, '1000', 287.40, 0.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-11-04', 'October electric bill (corrected)', 'CHK 1003', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '5100', 287.40, 0.00, NULL),
                    (2, '1000', 0.00, 287.40, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;

WITH e AS (
    INSERT INTO journal_entry (entry_date, description, reference, created_by)
    SELECT DATE '2026-11-10', 'Owner draw', 'CHK 1004', id FROM app_user WHERE username = 'demo'
    RETURNING id
)
INSERT INTO journal_line (entry_id, line_number, account_id, debit, credit, memo)
SELECT e.id, l.n, a.id, l.debit, l.credit, l.memo
  FROM e
 CROSS JOIN (VALUES (1, '3100', 2000.00, 0.00, NULL),
                    (2, '1000', 0.00, 2000.00, NULL)) AS l(n, code, debit, credit, memo)
  JOIN account a ON a.code = l.code;
