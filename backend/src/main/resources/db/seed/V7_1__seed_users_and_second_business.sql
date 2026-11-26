-- Dev profile only (DESIGN.md §6.3). V7 gave the V5 demo user the email demo@ledger.local and made it business admin
-- of Demo Company. This adds the other demo logins and a second business, so switching businesses and the roles can
-- be tried locally. Passwords (BCrypt, cost 10):
--   admin@ledger.local      / admin1234       system admin
--   bookkeeper@ledger.local / bookkeeper1234  user in Demo Company
--   second@ledger.local     / second1234      business admin of Second Company
--   demo@ledger.local       / demo1234        business admin of Demo Company, user in Second Company

UPDATE app_user SET display_name = 'Demo Owner' WHERE email = 'demo@ledger.local';

INSERT INTO app_user (email, password_hash, display_name, system_admin) VALUES
    ('admin@ledger.local',      '$2a$10$s7TlBAGYqF8bU7FyKO5CwulM4/T.sWfMrio4x86qw3MsnZaAnnlIG', 'System Admin', TRUE),
    ('bookkeeper@ledger.local', '$2a$10$hYsPqclzSEhgWTDOFZhJR./h4g5A7RRWEBgMXAaQY6FAzVOH6J27a', 'Bea Bookkeeper', FALSE),
    ('second@ledger.local',     '$2a$10$NEzPczrQjT/kUpr.E69Ul.Gd9SLQi45.3iljGnchVk4fp5U2/8kU2', 'Sam Second', FALSE);

INSERT INTO business_membership (business_id, user_id, role)
SELECT b.id, u.id, 'USER'
  FROM business b, app_user u
 WHERE b.name = 'Demo Company' AND u.email = 'bookkeeper@ledger.local';

INSERT INTO business (name) VALUES ('Second Company');

INSERT INTO business_membership (business_id, user_id, role)
SELECT b.id, u.id, m.role
  FROM business b
 CROSS JOIN (VALUES ('second@ledger.local', 'BUSINESS_ADMIN'), ('demo@ledger.local', 'USER')) AS m(email, role)
  JOIN app_user u ON u.email = m.email
 WHERE b.name = 'Second Company';

INSERT INTO account (business_id, code, name, type)
SELECT b.id, a.code, a.name, a.type
  FROM business b
 CROSS JOIN (VALUES ('1000', 'Cash',             'ASSET'),
                    ('3000', 'Owner''s Capital', 'EQUITY'),
                    ('4000', 'Consulting Revenue', 'REVENUE'),
                    ('5000', 'Software Expense', 'EXPENSE')) AS a(code, name, type)
 WHERE b.name = 'Second Company';

-- Three entries; numbers 1-3 are assigned per business by the V6 trigger.
WITH b AS (SELECT id FROM business WHERE name = 'Second Company'),
     u AS (SELECT id FROM app_user WHERE email = 'second@ledger.local'),
     e AS (
         INSERT INTO journal_entry (business_id, entry_date, description, created_by)
         SELECT b.id, d.entry_date, d.description, u.id
           FROM b, u, (VALUES (DATE '2026-10-01', 'Owner investment'),
                              (DATE '2026-10-15', 'Consulting invoice paid'),
                              (DATE '2026-10-20', 'Annual software licence')) AS d(entry_date, description)
         RETURNING id, business_id, description)
INSERT INTO journal_line (business_id, entry_id, line_number, account_id, debit, credit)
SELECT e.business_id, e.id, l.n, a.id, l.debit, l.credit
  FROM e
  JOIN (VALUES ('Owner investment',        1, '1000', 10000.00,     0.00),
               ('Owner investment',        2, '3000',     0.00, 10000.00),
               ('Consulting invoice paid', 1, '1000',  2500.00,     0.00),
               ('Consulting invoice paid', 2, '4000',     0.00,  2500.00),
               ('Annual software licence', 1, '5000',   600.00,     0.00),
               ('Annual software licence', 2, '1000',     0.00,   600.00))
       AS l(description, n, code, debit, credit) ON l.description = e.description
  JOIN account a ON a.business_id = e.business_id AND a.code = l.code;
