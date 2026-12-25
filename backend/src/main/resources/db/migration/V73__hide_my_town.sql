-- A member can keep their town off the cards and the profile other people see.
ALTER TABLE users ADD COLUMN town_hidden BOOLEAN NOT NULL DEFAULT FALSE;
