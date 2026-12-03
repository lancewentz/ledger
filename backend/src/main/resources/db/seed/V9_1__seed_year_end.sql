-- Dev profile only (DESIGN.md §6.5). Year-end settings for the demo businesses, and entries in their previous fiscal
-- year so the reports show prior years' income in Retained Earnings:
--   Demo Company   December year end (the default), Retained Earnings 3900 (set by V9), two entries in FY2025
--                  (prior-year income 6500.00), no lock date.
--   Second Company June year end, a new Retained Earnings account 3900, one entry in FY2026 (July 2025 - June 2026,
--                  prior-year income 1800.00), locked through 2026-06-30.
-- The entries are posted before the lock date is set: R11 would reject them afterwards.

WITH b AS (SELECT id FROM business WHERE name = 'Demo Company'),
     u AS (SELECT id FROM app_user WHERE email = 'demo@ledger.local'),
     e AS (
         INSERT INTO journal_entry (business_id, entry_date, description, reference, created_by)
         SELECT b.id, d.entry_date, d.description, d.reference, u.id
           FROM b, u, (VALUES (DATE '2025-11-15', 'Consulting before opening', 'INV 2025-001'),
                              (DATE '2025-12-15', 'December 2025 rent',        'CHK 0999'))
                AS d(entry_date, description, reference)
         RETURNING id, business_id, description)
INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit)
SELECT e.business_id, e.id, l.n, a.id, l.debit, l.credit
  FROM e
  JOIN (VALUES ('Consulting before opening', 1, '1000', 8000.00,    0.00),
               ('Consulting before opening', 2, '4100',    0.00, 8000.00),
               ('December 2025 rent',        1, '5000', 1500.00,    0.00),
               ('December 2025 rent',        2, '1000',    0.00, 1500.00))
       AS l(description, n, code, debit, credit) ON l.description = e.description
  JOIN account a ON a.business_id = e.business_id AND a.code = l.code;

UPDATE business b
   SET retained_earnings_account_id = a.id
  FROM account a
 WHERE b.name = 'Demo Company' AND a.business_id = b.id AND a.code = '3900';

INSERT INTO account (business_id, code, name, type)
SELECT id, '3900', 'Retained Earnings', 'EQUITY' FROM business WHERE name = 'Second Company';

WITH b AS (SELECT id FROM business WHERE name = 'Second Company'),
     u AS (SELECT id FROM app_user WHERE email = 'second@ledger.local'),
     e AS (
         INSERT INTO journal_entry (business_id, entry_date, description, created_by)
         SELECT b.id, DATE '2026-05-10', 'Consulting invoice paid (last fiscal year)', u.id FROM b, u
         RETURNING id, business_id)
INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit)
SELECT e.business_id, e.id, l.n, a.id, l.debit, l.credit
  FROM e
 CROSS JOIN (VALUES (1, '1000', 1800.00,    0.00),
                    (2, '4000',    0.00, 1800.00)) AS l(n, code, debit, credit)
  JOIN account a ON a.business_id = e.business_id AND a.code = l.code;

UPDATE business b
   SET fiscal_year_end_month        = 6,
       retained_earnings_account_id = a.id,
       locked_through               = DATE '2026-06-30',
       locked_through_changed_at    = now(),
       locked_through_changed_by    = (SELECT id FROM app_user WHERE email = 'second@ledger.local')
  FROM account a
 WHERE b.name = 'Second Company' AND a.business_id = b.id AND a.code = '3900';
