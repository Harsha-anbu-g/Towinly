-- Older versions could save the signed link a page was shown. The photo is real, only the
-- signature after the ? is spent, so keep the plain address.
UPDATE elder_profiles SET photo_url = split_part(photo_url, '?', 1)
WHERE photo_url LIKE '%.amazonaws.com/photos/' || user_id || '/%?%';
UPDATE helper_profiles SET photo_url = split_part(photo_url, '?', 1)
WHERE photo_url LIKE '%.amazonaws.com/photos/' || user_id || '/%?%';
UPDATE users SET photo_url = split_part(photo_url, '?', 1)
WHERE photo_url LIKE '%.amazonaws.com/photos/' || id || '/%?%';

-- A stored photo has to be one its owner uploaded, or a demo picture. V68 cleared other
-- members' folders; this clears outside sites and addresses that only look like the owner's folder.
UPDATE elder_profiles SET photo_url = NULL
WHERE photo_url NOT LIKE '/demo/%'
  AND photo_url NOT LIKE 'https://towin-uploads.s3.us-east-1.amazonaws.com/demo/%'
  AND photo_url !~ ('^https://[a-z0-9.-]+\.s3(\.[a-z0-9-]+)?\.amazonaws\.com/photos/' || user_id || '/[A-Za-z0-9_-]+(\.[A-Za-z0-9]+)?$');
UPDATE helper_profiles SET photo_url = NULL
WHERE photo_url NOT LIKE '/demo/%'
  AND photo_url NOT LIKE 'https://towin-uploads.s3.us-east-1.amazonaws.com/demo/%'
  AND photo_url !~ ('^https://[a-z0-9.-]+\.s3(\.[a-z0-9-]+)?\.amazonaws\.com/photos/' || user_id || '/[A-Za-z0-9_-]+(\.[A-Za-z0-9]+)?$');
UPDATE users SET photo_url = NULL
WHERE photo_url NOT LIKE '/demo/%'
  AND photo_url NOT LIKE 'https://towin-uploads.s3.us-east-1.amazonaws.com/demo/%'
  AND photo_url !~ ('^https://[a-z0-9.-]+\.s3(\.[a-z0-9-]+)?\.amazonaws\.com/photos/' || id || '/[A-Za-z0-9_-]+(\.[A-Za-z0-9]+)?$');

-- V69 took the trust steps away from friendships without an elder, so those people's scores
-- are worked out again at the next start (TrustScoreRebase).
UPDATE users SET trust_score_version = 0
WHERE id IN (SELECT user_a FROM connections WHERE type = 'PEER' UNION SELECT user_b FROM connections WHERE type = 'PEER');

-- A review of a finished request stays its own review after the request is deleted.
ALTER TABLE reviews ADD COLUMN IF NOT EXISTS about_a_request BOOLEAN NOT NULL DEFAULT FALSE;
