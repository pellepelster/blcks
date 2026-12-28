# Accepted risks

Risks of blcks that are known and that we decided to accept. Delete an entry when its risk does not exist anymore.

## Too much replicated data stops the cluster

- **Risk:** A node stores its snapshot as one value in the database. SQLite allows at most 1 GB for one value. The size
  of the replicated data has no limit.
- **Effect:** When the snapshot becomes larger than 1 GB, the node cannot store it, and the node stops. All nodes have
  the same data, thus all nodes stop. After a restart, each node stops again at its next snapshot.
- **Why we accept it:** The replicated data is small, e.g. settings. Only an administrator can write this much data.
- **When to decide again:** Before a feature replicates large data, e.g. files.
