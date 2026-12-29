-- Who is or was a user of the cluster, as far as this app has seen them. Administrators are not in here, because
-- nobody knows whether they are gone.

CREATE TABLE users (
    name TEXT PRIMARY KEY,
    -- When it was noticed that the user was deleted, in milliseconds since 1970. Null while they exist.
    missing_since INTEGER
) STRICT;
