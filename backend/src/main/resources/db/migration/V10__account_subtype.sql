-- Account subtypes (DESIGN.md §5.1, §6.6). An optional marker the reports read instead of guessing from names:
--   CASH  (ASSET only):  cash and bank accounts, summed as "Cash" on the dashboard;
--   DRAWS (EQUITY only): owner's draws or dividends, closed at year end like revenue and expense (§5.5).

ALTER TABLE account
    ADD COLUMN subtype VARCHAR(10)
        CONSTRAINT account_subtype_matches_type
        CHECK (subtype IS NULL
               OR (subtype = 'CASH' AND type = 'ASSET')
               OR (subtype = 'DRAWS' AND type = 'EQUITY'));

-- Keep what the dashboard counted as cash before (asset accounts named cash, bank, checking or savings).
UPDATE account
   SET subtype = 'CASH'
 WHERE type = 'ASSET' AND name ~* '\m(cash|bank|checking|savings)\M';
