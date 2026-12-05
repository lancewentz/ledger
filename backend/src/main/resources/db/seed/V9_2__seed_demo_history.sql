-- Dev profile only (DESIGN.md §6.3). More history for Demo Company (December year end), so the reports and the
-- year-end close have several past fiscal years to show, not just the current and the previous one:
--   FY2023  9 entries, net income 6060.25 (one invoice still open at year end, paid in January 2024)
--   FY2024  9 entries, net income 1525.80
--   FY2025  7 more entries next to V9_1's two, net income 281.90 (6781.90 with V9_1's)
-- Prior years' income before FY2026 becomes 14367.95 and cash grows by 9467.95. Accounts receivable from these
-- entries nets to zero. No reversals and no lock date (the end-to-end tests post to Demo Company with past dates).
-- Entry numbers continue after the existing ones (R9 numbers in posting order, not by date).

WITH b AS (SELECT id FROM business WHERE name = 'Demo Company'),
     u AS (SELECT id FROM app_user WHERE email = 'demo@ledger.local'),
     e AS (
         INSERT INTO journal_entry (business_id, entry_date, description, reference, created_by)
         SELECT b.id, d.entry_date, d.description, d.reference, u.id
           FROM b, u, (VALUES
                (DATE '2023-01-03', 'Owner investment (sole proprietorship)', NULL),
                (DATE '2023-02-01', 'Office supplies',                        'CHK 0101'),
                (DATE '2023-03-31', 'Q1 2023 consulting billed',              'INV 2023-001'),
                (DATE '2023-04-20', 'Payment for Q1 2023 consulting',         'INV 2023-001'),
                (DATE '2023-06-30', 'Cash sales, first half of 2023',         NULL),
                (DATE '2023-07-01', 'Rent, July-December 2023',               'CHK 0102'),
                (DATE '2023-09-15', 'Utilities, third quarter 2023',          'CHK 0103'),
                (DATE '2023-12-15', 'Owner draw 2023',                        'CHK 0104'),
                (DATE '2023-12-31', 'December 2023 consulting billed',        'INV 2023-002'),
                (DATE '2024-01-20', 'Payment for December 2023 consulting',   'INV 2023-002'),
                (DATE '2024-02-10', 'Laptop bought on account',               'PO-0201'),
                (DATE '2024-03-10', 'Paid for laptop',                        'CHK 0201'),
                (DATE '2024-04-30', 'Consulting paid on completion',          'INV 2024-001'),
                (DATE '2024-06-30', 'Rent, January-June 2024',                'CHK 0202'),
                (DATE '2024-08-31', 'Part-time help, summer 2024',            'PAYROLL 2024-08'),
                (DATE '2024-10-15', 'Cash sales, autumn 2024',                NULL),
                (DATE '2024-12-20', 'Owner draw 2024',                        'CHK 0203'),
                (DATE '2024-12-31', 'Rent, July-December 2024',               'CHK 0204'),
                (DATE '2025-02-14', 'February 2025 consulting billed',        'INV 2025-FEB'),
                (DATE '2025-03-20', 'Payment for February 2025 consulting',   'INV 2025-FEB'),
                (DATE '2025-05-31', 'Utilities, January-May 2025',            'CHK 0301'),
                (DATE '2025-07-15', 'Cash sales, summer 2025',                NULL),
                (DATE '2025-09-30', 'Supplies, third quarter 2025',           'CHK 0302'),
                (DATE '2025-11-30', 'Rent, January-November 2025',            'CHK 0303'),
                (DATE '2025-12-10', 'Owner draw 2025',                        'CHK 0304'))
                AS d(entry_date, description, reference)
          ORDER BY d.entry_date
         RETURNING id, business_id, description)
INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit)
SELECT e.business_id, e.id, l.n, a.id, l.debit, l.credit
  FROM e
  JOIN (VALUES
        ('Owner investment (sole proprietorship)', 1, '1000', 10000.00,     0.00),
        ('Owner investment (sole proprietorship)', 2, '3000',     0.00, 10000.00),
        ('Office supplies',                        1, '5200',   450.00,     0.00),
        ('Office supplies',                        2, '1000',     0.00,   450.00),
        ('Q1 2023 consulting billed',              1, '1100',  4200.00,     0.00),
        ('Q1 2023 consulting billed',              2, '4100',     0.00,  4200.00),
        ('Payment for Q1 2023 consulting',         1, '1000',  4200.00,     0.00),
        ('Payment for Q1 2023 consulting',         2, '1100',     0.00,  4200.00),
        ('Cash sales, first half of 2023',         1, '1000',  2850.50,     0.00),
        ('Cash sales, first half of 2023',         2, '4000',     0.00,  2850.50),
        ('Rent, July-December 2023',               1, '5000',  3000.00,     0.00),
        ('Rent, July-December 2023',               2, '1000',     0.00,  3000.00),
        ('Utilities, third quarter 2023',          1, '5100',   640.25,     0.00),
        ('Utilities, third quarter 2023',          2, '1000',     0.00,   640.25),
        ('Owner draw 2023',                        1, '3100',  1500.00,     0.00),
        ('Owner draw 2023',                        2, '1000',     0.00,  1500.00),
        ('December 2023 consulting billed',        1, '1100',  3100.00,     0.00),
        ('December 2023 consulting billed',        2, '4100',     0.00,  3100.00),
        ('Payment for December 2023 consulting',   1, '1000',  3100.00,     0.00),
        ('Payment for December 2023 consulting',   2, '1100',     0.00,  3100.00),
        ('Laptop bought on account',               1, '1500',  2400.00,     0.00),
        ('Laptop bought on account',               2, '2000',     0.00,  2400.00),
        ('Paid for laptop',                        1, '2000',  2400.00,     0.00),
        ('Paid for laptop',                        2, '1000',     0.00,  2400.00),
        ('Consulting paid on completion',          1, '1000',  5600.00,     0.00),
        ('Consulting paid on completion',          2, '4100',     0.00,  5600.00),
        ('Rent, January-June 2024',                1, '5000',  3000.00,     0.00),
        ('Rent, January-June 2024',                2, '1000',     0.00,  3000.00),
        ('Part-time help, summer 2024',            1, '5300',  2200.00,     0.00),
        ('Part-time help, summer 2024',            2, '1000',     0.00,  2200.00),
        ('Cash sales, autumn 2024',                1, '1000',  4125.80,     0.00),
        ('Cash sales, autumn 2024',                2, '4000',     0.00,  4125.80),
        ('Owner draw 2024',                        1, '3100',  2500.00,     0.00),
        ('Owner draw 2024',                        2, '1000',     0.00,  2500.00),
        ('Rent, July-December 2024',               1, '5000',  3000.00,     0.00),
        ('Rent, July-December 2024',               2, '1000',     0.00,  3000.00),
        ('February 2025 consulting billed',        1, '1100',  3900.00,     0.00),
        ('February 2025 consulting billed',        2, '4100',     0.00,  3900.00),
        ('Payment for February 2025 consulting',   1, '1000',  3900.00,     0.00),
        ('Payment for February 2025 consulting',   2, '1100',     0.00,  3900.00),
        ('Utilities, January-May 2025',            1, '5100',   712.60,     0.00),
        ('Utilities, January-May 2025',            2, '1000',     0.00,   712.60),
        ('Cash sales, summer 2025',                1, '1000',  2980.40,     0.00),
        ('Cash sales, summer 2025',                2, '4000',     0.00,  2980.40),
        ('Supplies, third quarter 2025',           1, '5200',   385.90,     0.00),
        ('Supplies, third quarter 2025',           2, '1000',     0.00,   385.90),
        ('Rent, January-November 2025',            1, '5000',  5500.00,     0.00),
        ('Rent, January-November 2025',            2, '1000',     0.00,  5500.00),
        ('Owner draw 2025',                        1, '3100',  2000.00,     0.00),
        ('Owner draw 2025',                        2, '1000',     0.00,  2000.00))
       AS l(description, n, code, debit, credit) ON l.description = e.description
  JOIN account a ON a.business_id = e.business_id AND a.code = l.code;
