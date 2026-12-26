-- Stored files the file store refused to delete. An hourly job tries them again.
CREATE TABLE files_to_delete (
    file_key TEXT PRIMARY KEY,
    added_at TIMESTAMP NOT NULL DEFAULT NOW(),
    tries INTEGER NOT NULL DEFAULT 1
);
