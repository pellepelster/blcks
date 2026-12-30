# Node

How a node is set up. The rules of this document have the prefix `NODE`.

- `NODE-1` **The config file only forms the cluster.** The config file of a node has only what the node needs to
  start or join its cluster, and the admin token. The admin token is there because nobody can log in to a new cluster
  without it. All settings of modules are in the key-value store (`DATA-4`).
