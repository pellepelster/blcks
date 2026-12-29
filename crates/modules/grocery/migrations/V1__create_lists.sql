-- IDs are never used again, because clients keep them. What is deleted stays as a row with the time when it
-- was deleted. All times are milliseconds since 1970.

CREATE TABLE lists (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    owner TEXT NOT NULL,
    name TEXT NOT NULL,
    shared INTEGER NOT NULL CHECK (shared IN (0, 1)),
    icon TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER,
    deleted_at INTEGER
) STRICT;
CREATE INDEX lists_of_owner ON lists (owner);
CREATE UNIQUE INDEX lists_name ON lists (owner, name) WHERE deleted_at IS NULL;

-- The key of a name is the same for all spellings of it that mean the same.
CREATE TABLE categories (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    list_id INTEGER NOT NULL REFERENCES lists (id),
    name TEXT NOT NULL,
    name_key TEXT NOT NULL,
    icon TEXT,
    position INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    updated_at INTEGER,
    deleted_at INTEGER
) STRICT;
CREATE INDEX categories_of_list ON categories (list_id);
CREATE UNIQUE INDEX categories_name ON categories (list_id, name_key) WHERE deleted_at IS NULL;

-- An item without the time when it was bought is still to buy.
CREATE TABLE items (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    list_id INTEGER NOT NULL REFERENCES lists (id),
    owner TEXT NOT NULL,
    name TEXT NOT NULL,
    name_key TEXT NOT NULL,
    -- In thousandths, so that it is exact.
    amount INTEGER CHECK (amount > 0),
    unit TEXT CHECK (unit IS NULL OR amount IS NOT NULL),
    category_id INTEGER REFERENCES categories (id),
    checked_at INTEGER,
    created_at INTEGER NOT NULL,
    updated_at INTEGER,
    deleted_at INTEGER
) STRICT;
CREATE INDEX items_name ON items (list_id, name_key);
CREATE INDEX items_to_buy ON items (list_id) WHERE deleted_at IS NULL AND checked_at IS NULL;
CREATE INDEX items_of_category ON items (category_id);
