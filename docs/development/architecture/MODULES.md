# Modules

What the modules of a node have in common. The rules of this document have the prefix `MODULE`.

- `MODULE-1` **Each module instance has a unique id.** A node can have more than one instance of the same module. No two
  instances on a node have the same id. An id has only the characters `a-z`, `0-9` and `-`, and starts with a letter,
  e.g. `cluster`. In the other rules, "module" means one module instance.
- `MODULE-2` **The id of a module never changes.** It stays the same when the module gets a new name, because the
  stored data of the module is found by it (`MODULE-4`). The id of a deleted module is never used again.
- `MODULE-4` **Each module has its own directory.** A module stores all its data below
  `<controller data directory>/modules/<module id>/`, e.g. `modules/cluster/`. The name of the directory is the id of
  the module (`MODULE-1`), never its display name.
- `MODULE-5` **A module uses only its own directory.** It never reads or writes the directory of another module. It
  gets the data of another module only through that module. Only the module that manages the data directory counts the
  files of other modules and their sizes, but it never opens these files. Thus a module can change how it stores its
  data without a change to other modules.
- `MODULE-6` **Each module reports its health.** The value is `healthy`, `degraded` or `unavailable`. A module can add
  details in any structure, but never a secret or stored content. The health of a node is the worst value of its
  modules.
- `MODULE-7` **Each API endpoint needs a permission.** The API accepts a request only with a valid token that has the
  permission of the endpoint. Only the files of the web app and the endpoints to log in are available without a token.
- `MODULE-8` **All HTTP endpoints use axum.** No part of a node serves HTTP with another library.
- `MODULE-9` **Only the API module serves HTTP.** No other part of a node has its own HTTP server. Thus each endpoint is
  protected in the same place (`MODULE-7`).
