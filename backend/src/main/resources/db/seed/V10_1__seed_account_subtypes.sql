-- Dev profile only (DESIGN.md §6.3). Account subtypes for the demo businesses. V10 already marked the accounts named
-- Cash as CASH; this marks Demo Company's Owner's Draws (3100) as DRAWS, so earlier years' draws (6000.00 before FY2026)
-- close into Retained Earnings: it becomes 14367.95 - 6000.00 = 8367.95 as of FY2026. Second Company has no draws
-- account.

UPDATE account a
   SET subtype = 'DRAWS'
  FROM business b
 WHERE b.name = 'Demo Company' AND a.business_id = b.id AND a.code = '3100';
