# System

What all parts of a node have in common. The rules of this document have the prefix `SYSTEM`. The other documents add to
these rules and do not repeat them.

- `SYSTEM-1` **All ids have the same form.** An id that a node uses has only the characters `a-z`, `0-9` and `-`, and
  starts with a letter, e.g. `node-data`. Thus an id is safe in a path, in an address and in a log. The id of a node and
  random ids are exceptions, because they are a hostname by default and UUIDs.
