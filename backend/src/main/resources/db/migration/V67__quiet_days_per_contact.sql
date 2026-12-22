-- Each emergency contact has their own number of quiet days, so each one needs
-- to remember when they were last told.
ALTER TABLE emergency_contacts ADD COLUMN inactivity_alerted_at TIMESTAMP;

UPDATE emergency_contacts c
SET inactivity_alerted_at = u.inactivity_alerted_at
FROM users u
WHERE u.id = c.elder_id;
