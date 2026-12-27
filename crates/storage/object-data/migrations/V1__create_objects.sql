-- Without row IDs, everything is part of the table. So damages are found by reading it.
CREATE TABLE objects (key TEXT PRIMARY KEY, entry BLOB NOT NULL) STRICT, WITHOUT ROWID;
