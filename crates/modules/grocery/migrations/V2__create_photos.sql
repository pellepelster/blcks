-- The content is in the object storage, below the name of the object. Photos that no item uses are deleted
-- some time later.

CREATE TABLE photos (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    object TEXT NOT NULL UNIQUE,
    owner TEXT NOT NULL,
    content_type TEXT NOT NULL,
    size INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    -- Null while an item has it.
    unused_since INTEGER
) STRICT;

ALTER TABLE items ADD COLUMN photo_id INTEGER REFERENCES photos (id) ON DELETE SET NULL;
CREATE INDEX items_of_photo ON items (photo_id) WHERE photo_id IS NOT NULL;
