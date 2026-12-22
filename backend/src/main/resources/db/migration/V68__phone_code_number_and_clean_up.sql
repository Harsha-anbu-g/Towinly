-- The number a code was texted to, so a code never proves a different number.
ALTER TABLE users ADD COLUMN phone_otp_for VARCHAR(20);
UPDATE users SET phone_otp_for = phone WHERE phone_otp IS NOT NULL;

-- Open reunions whose organiser was blocked, unlinked or is no longer a fully
-- trusted friend go back to "Who plans". Same rule as ReunionOrganiserAccess.
UPDATE reunions r
SET organiser_id = NULL, organiser_kind = NULL, step = 'ORGANISER'
WHERE r.organiser_id IS NOT NULL
  AND r.step IN ('FINDING', 'PLAN')
  AND (
    EXISTS (SELECT 1 FROM user_blocks b
            WHERE (b.blocker_user_id = r.elder_id AND b.blocked_user_id = r.organiser_id)
               OR (b.blocker_user_id = r.organiser_id AND b.blocked_user_id = r.elder_id))
    OR (
      NOT EXISTS (SELECT 1 FROM family_links f
                  WHERE f.elder_id = r.elder_id AND f.family_user_id = r.organiser_id AND f.status = 'ACTIVE')
      AND NOT EXISTS (SELECT 1 FROM connections c
                      WHERE ((c.user_a = r.elder_id AND c.user_b = r.organiser_id)
                          OR (c.user_a = r.organiser_id AND c.user_b = r.elder_id))
                        AND c.type IN ('SOCIAL', 'SERVICE')
                        AND c.status IN ('ACTIVE', 'PAUSED')
                        AND c.current_trust_level = 6)
    )
  );

-- The addresses as they were before V68 and V70 clean them, so a photo cleared by mistake
-- can be put back. The rows go with the account.
CREATE TABLE photo_addresses_before_clean_up (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kept_in VARCHAR(20) NOT NULL,
    photo_url TEXT NOT NULL
);
INSERT INTO photo_addresses_before_clean_up (user_id, kept_in, photo_url)
SELECT id, 'users', photo_url FROM users WHERE photo_url IS NOT NULL
UNION ALL SELECT user_id, 'elder_profiles', photo_url FROM elder_profiles WHERE photo_url IS NOT NULL
UNION ALL SELECT user_id, 'helper_profiles', photo_url FROM helper_profiles WHERE photo_url IS NOT NULL;
CREATE INDEX idx_photo_addresses_before_clean_up_user ON photo_addresses_before_clean_up (user_id);

-- A stored photo has to be one its owner uploaded.
UPDATE elder_profiles SET photo_url = NULL
WHERE photo_url LIKE '%.amazonaws.com/%' AND photo_url NOT LIKE '%.amazonaws.com/photos/' || user_id || '/%';
UPDATE helper_profiles SET photo_url = NULL
WHERE photo_url LIKE '%.amazonaws.com/%' AND photo_url NOT LIKE '%.amazonaws.com/photos/' || user_id || '/%';
UPDATE users SET photo_url = NULL
WHERE photo_url LIKE '%.amazonaws.com/%' AND photo_url NOT LIKE '%.amazonaws.com/photos/' || id || '/%';
