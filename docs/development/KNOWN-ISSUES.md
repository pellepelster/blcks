# Known issues

Problems of blcks that are known and not solved. Delete an entry when its problem is solved.

## A node that lost its data cannot come back

- **Problem:** A node that lost its data directory gets a new internal identity. The cluster rejects it, because the
  old member still has its node ID. No command removes a member.
- **Effect:** The node can only join with a different node ID. The old member stays in the cluster and keeps its vote.
  In a cluster of two voters, no change is possible after one of them lost its data.
- **Possible solution:** A command that removes a member, e.g. `blcks remove-node <id>`. This is not sufficient for a
  cluster of two voters, because a majority must also agree to remove a member.

## Large data can stop the replication

- **Problem:** A node sends a snapshot as one JSON message. The other node must receive and store it in less than 60
  seconds. If it does not, the transfer starts again from the beginning. The snapshot must also fit into memory, and
  the database is blocked while a node makes the snapshot. All keys and values together have a limit of
  32 MiB, but as JSON they can use up to six times as much.
- **Effect:** With a slow connection, a node that needs a snapshot possibly never gets the current data.
  This was found in the code and was not reproduced.
- **Possible solution:** Send the snapshot in parts and continue an interrupted transfer.

## A wrong secret at the first start stays in use

- **Problem:** The first start with `--cluster-bootstrap` or `--cluster-peer` creates the database with the secret of
  the config file, also if this secret is wrong.
- **Effect:** After the secret is corrected, the node cannot open its database.
- **Workaround:** If the node never joined a cluster, delete its data directory and start it again.

## Nothing uses the object storage

- **Problem:** No feature stores or reads objects. But each start opens the object storage, and each rotation of the
  secret processes it.
- **Effect:** `blcks-object-data` and most of `blcks-file-data` are code without a use.
- **Decision needed:** Keep the object storage for a planned feature, or remove it.
