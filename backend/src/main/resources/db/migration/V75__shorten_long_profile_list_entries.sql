-- A single interest, language, skill or hobby may have at most 100 letters from now on.
-- Longer ones already stored are cut, so their owners can still save their profile.
UPDATE elder_profiles SET
    interests = ARRAY(SELECT left(entry, 100) FROM unnest(interests) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(interests) AS entry WHERE length(entry) > 100);
UPDATE elder_profiles SET
    languages = ARRAY(SELECT left(entry, 100) FROM unnest(languages) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(languages) AS entry WHERE length(entry) > 100);
UPDATE helper_profiles SET
    skills_offered = ARRAY(SELECT left(entry, 100) FROM unnest(skills_offered) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(skills_offered) AS entry WHERE length(entry) > 100);
UPDATE helper_profiles SET
    languages = ARRAY(SELECT left(entry, 100) FROM unnest(languages) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(languages) AS entry WHERE length(entry) > 100);
UPDATE helper_profiles SET
    availability_days = ARRAY(SELECT left(entry, 100) FROM unnest(availability_days) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(availability_days) AS entry WHERE length(entry) > 100);
UPDATE helper_profiles SET
    availability_times = ARRAY(SELECT left(entry, 100) FROM unnest(availability_times) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(availability_times) AS entry WHERE length(entry) > 100);
UPDATE helper_profiles SET
    hobbies = ARRAY(SELECT left(entry, 100) FROM unnest(hobbies) WITH ORDINALITY AS list(entry, place) ORDER BY place)
WHERE EXISTS (SELECT 1 FROM unnest(hobbies) AS entry WHERE length(entry) > 100);
