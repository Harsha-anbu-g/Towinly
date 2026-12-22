ALTER TABLE family_links ADD COLUMN last_requested_at TIMESTAMP;
UPDATE family_links SET last_requested_at = created_at;

UPDATE reunions
SET step = 'ORGANISER', organiser_kind = NULL
WHERE organiser_id IS NULL AND step IN ('FINDING', 'PLAN');
