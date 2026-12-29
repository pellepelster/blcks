# Accepted risks

Risks of blcks that are known and that we decided to accept. Delete an entry when its risk does not exist anymore.

## Too much replicated data stops the cluster

- **Risk:** A node stores its snapshot as one value in the database. SQLite allows at most 1 GB for one value. The size
  of the replicated data has no limit.
- **Effect:** When the snapshot becomes larger than 1 GB, the node cannot store it, and the node stops. All nodes have
  the same data, thus all nodes stop. After a restart, each node stops again at its next snapshot.
- **Why we accept it:** The replicated data is small, e.g. settings. Only an administrator can write this much data.
- **When to decide again:** Before a feature replicates large data, e.g. files.

## A node without a connection to the cluster accepts deleted users

- **Risk:** Each node checks the users in its own copy of the replicated data. A node without a connection to the
  cluster does not get changes.
- **Effect:** When an administrator deletes a user or signs them out, their session on this node stays valid until the
  node is connected again, or until the session ends after 8 hours. The session of an app does not end after 8 hours.
  A deleted user can also start a new session on this node.
- **Why we accept it:** If a node without a connection accepted no users, a failure of the network would lock out all
  users.
- **When to decide again:** Before users get access to data that is on more than one node.
