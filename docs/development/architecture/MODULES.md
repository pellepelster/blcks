# Modules

What the modules of a node have in common. The rules of this document have the prefix `MODULE`.

- `MODULE-1` **Each module has a type.** The type says what kind of module it is, e.g. `cluster`. Different kinds of
  modules never have the same type. A type has the form of an id (`SYSTEM-1`).
- `MODULE-2` **Each module has a unique id.** No two modules of the same type on a node have the same id. The id is
  `default`, unless the module sets a different one. An id has the form of `SYSTEM-1`. In all rules, "module" means one
  module instance.
- `MODULE-3` **The type and id never change.** They stay the same when the module gets a new display name, because the
  stored data of the module is found by them (`MODULE-4`). The type of a deleted kind of module is never used again.
- `MODULE-4` **Each module has its own directory.** A module stores all its data below
  `<controller data directory>/modules/<type>/<id>/`, e.g. `modules/cluster/default/`. The name of the directory never
  contains the display name.
- `MODULE-5` **A module uses only its own directory.** It never reads or writes the directory of another module. It gets
  the data of another module only through that module. Only the module that manages the data directory counts the files
  of other modules and their sizes, but it never opens these files. Thus a module can change how it stores its data
  without a change to other modules.
- `MODULE-6` **Each module reports its health.** The value is `healthy`, `degraded` or `unavailable`. A module can add
  details in any structure, but never a secret or stored content. The health of a node is the worst value of its
  modules.
