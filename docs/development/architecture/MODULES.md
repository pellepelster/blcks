# Modules

What the modules of a node have in common. The rules of this document have the prefix `MODULE`.

- `MODULE-1` **Each module has a type.** The type says what kind of module it is, e.g. `cluster`. Different kinds of
  modules never have the same type. A type has the form of an id (`NAMING-1`).
- `MODULE-2` **Each module has a unique id.** No two modules of the same type on a node have the same id. The id is
  `default`, unless the module sets a different one. An id has the form of `NAMING-1`. In all rules, "module" means one
  module instance.
- `MODULE-3` **The type and id never change.** They stay the same when the module gets a new display name, because the
  stored data of the module is found by them (`MODULE-4`). The type of a deleted kind of module is never used again.
- `MODULE-4` **Each module has its own directory.** A module stores all its data below
  `<controller data directory>/modules/<type>/<id>/`, e.g. `modules/cluster/default/`.
- `MODULE-5` **A module uses only its own directory.** It never reads or writes the directory of another module. It gets
  the data of another module only through that module. Only the module that manages the data directory counts the files
  of other modules and their sizes, but it never opens these files. Thus a module can change how it stores its data
  without a change to other modules.
- `MODULE-6` **Each module reports its health.** The value is `healthy`, `degraded` or `unavailable`. A module can add
  details in any structure, but never a secret or stored content. The health of a node is the worst value of its
  modules.
- `MODULE-10` **The API path names the module.** The path of each API endpoint of a module starts with `/v1/<type>/`,
  e.g. `/v1/cluster/status`. If the id of the module is not `default`, the path starts with `/v1/<type>/<id>/`, e.g.
  `/v1/cluster/second/status`. If the module has a group, the group comes before the type (`MODULE-11`). An id is never
  equal to the first part of an endpoint that comes after the type, e.g. `status`. A type is never equal to the first
  part of a path that belongs to no module, e.g. `health`. Thus each path belongs to only one module.
- `MODULE-11` **A module can have a group.** Modules that do the same task in different ways have the same group, e.g.
  `login`. The API paths of such a module start with `/v1/<group>/<type>/`, e.g. `/v1/login/admin-token/begin`. A group
  has the form of an id (`NAMING-1`). It is never equal to a type, or to the first part of a path that belongs to no
  module. A group changes only the API paths, not the directory of the module (`MODULE-4`).
- `MODULE-12` **A module describes its settings.** A setting is a value that an administrator can change while the node
  runs, e.g. an API key. The module describes the name, the type, the default and the limits of each setting. The name
  has the form of an id (`NAMING-1`). The cluster module stores the values, thus they are the same on all nodes. A
  module gets only its own settings. The API paths are `/v1/settings` for the descriptions and the path of the module
  (`MODULE-10`, `MODULE-11`) with `/settings` for the values. A secret value is never shown or logged.
- `MODULE-13` **Each module has a navigation entry.** The navigation of the console shows one entry for each module,
  with the display name of the module. The entry opens the page of the module, which shows its health (`MODULE-6`) and
  its settings (`MODULE-12`), if it has settings. Modules with the same type and the same id on different nodes have
  one entry together. The console makes the entry and the page from what the module describes, thus a new module needs
  no change to the console.
- `MODULE-14` **A module can have an off switch.** A module can have a setting (`MODULE-12`) that turns it on or off on
  all nodes. A module without this setting is always on. A module that is off does no work and accepts no requests,
  except for its health and its settings. It keeps its data, thus it continues with the same data when it is on again.
