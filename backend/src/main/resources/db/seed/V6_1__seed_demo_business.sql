-- Dev profile only (DESIGN.md §6.3): V6 moved the V5 demo data into 'Default Business'; give it its demo name.
UPDATE business SET name = 'Demo Company' WHERE name = 'Default Business';
