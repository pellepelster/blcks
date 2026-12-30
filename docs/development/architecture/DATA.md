# Data

How a node stores its data. The rules of this document have the prefix `DATA`.

- `DATA-1` **No content outside the data directory.** A node stores content only below its data directory. Content is
  all that a node keeps on disk, e.g. the Raft log, the replicated data, snapshots, keys and temporary files. It never
  writes content to another place, e.g. `/tmp`.
- `DATA-2` **All stored data uses envelope encryption.** A node encrypts all content of its data directory with a
  random data key. It stores the data key only encrypted, with a key that it derives from the secret of the cluster.
  Thus a rotation of the secret encrypts only the data key again, not the data.
- `DATA-3` **Two parts of a node use the data directory.** The file storage reads and writes all files of the data
  directory, except for databases and their keys. The database storage reads and writes these. No other part of a node
  uses the data directory directly. Thus the encryption and the safe writing of files are only in these two places.
- `DATA-4` **Cluster-wide state goes through the key-value store.** A node writes state that is the same on all nodes,
  e.g. the configuration of the modules, only through the key-value store of the cluster. Thus a majority of the voting
  nodes has stored each change before it is confirmed. The members and the id of the cluster are exceptions, because the
  key-value store needs them to work.
- `DATA-5` **Each list entry has its own key.** A module that has a list of cluster-wide data stores each entry with its
  own key `modules/<type>/<id>/<list>/<entry>` in the key-value store (`DATA-4`), e.g.
  `modules/users/default/accounts/<user>`. Thus changes of different entries at the same time do not get lost. A module
  reads and changes only entries below its own key.
