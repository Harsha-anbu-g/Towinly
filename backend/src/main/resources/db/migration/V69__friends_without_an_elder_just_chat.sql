-- The trust steps begin with the elder. Two people who are neither an elder can never
-- start them, so their friendship is a plain chat. Same rule as ConnectionTypes.
UPDATE connections c
SET type = 'PEER', current_trust_level = 0, banked_trust_level = NULL,
    confirmed_by_a = false, confirmed_by_b = false
FROM users a, users b
WHERE a.id = c.user_a AND b.id = c.user_b
  AND c.type IN ('SOCIAL', 'SERVICE')
  AND a.role NOT IN ('ELDER', 'BOTH')
  AND b.role NOT IN ('ELDER', 'BOTH');
