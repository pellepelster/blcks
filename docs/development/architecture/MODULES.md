# Modules

What the modules of a node have in common. The rules of this document have the prefix `MODULE`.

- `MODULE-1` **Each module has a type.** The type says what kind of module it is, e.g. `cluster`, and conforms to
  `NAMING-1`. Different kinds of modules never have the same type. A type never changes and is never used again, because
  the stored data of the module is found by it.
- `MODULE-2` **Only modules that share a type have ids.** If a node can have more than one module of a type, each of
  them has a different id, which conforms to `NAMING-1`. A module of any other type has no id, and its paths and keys do
  not have the part `<id>` that other rules show. An id never changes, and a type never changes between the two, because
  the stored data of the module is found by them.
- `MODULE-3` **A module uses only its own directory.** A module stores all its data below
  `<controller data directory>/modules/<type>/<id>/`, and gets the data of another module only through that module. Only
  the module that manages the data directory counts the files of other modules and their sizes, but never opens them.
- `MODULE-4` **Each module reports its health.** The health is `healthy`, `degraded` or `unavailable`. A module can
  add details, but never a secret or stored content. The health of a node is the worst health of its modules.
- `MODULE-5` **The API path names the module.** All API endpoints of a module are below `/v1/<group>/<type>/<id>/`, e.g.
  `/v1/login/admin-token/begin`. Modules that do the same task in different ways have the same group. The path has a
  group or an id only if the module has one, e.g. `/v1/grocery/lists` has neither. Endpoints that are only for
  administrators, and no others, are below `admin` in the path of the module, e.g. `/v1/cluster/admin/status`, or below
  `/v1/admin/` if they belong to no module. Groups, types and ids are never `admin` and never equal to another part at
  the same place in a path, thus each path belongs to only one module.
- `MODULE-6` **A module describes its configuration.** The configuration has the values that an administrator can change
  while the node runs, e.g. an API key. The module describes the name, the type, the default and the limits of each
  value. The values are the same on all nodes, and a module gets only its own. The API has them at `admin/configuration`
  below the path of the module, and all descriptions at `/v1/admin/configuration`. A secret value is never shown or
  logged.
- `MODULE-7` **Each module has a navigation entry.** The entry has the display name of the module and opens a page with
  its health and its configuration. Modules with the same type and the same id on different nodes have one entry
  together. The console makes both from what the module describes, thus a new module needs no change to the console. A
  module that manages its own data can have one more tab on its page, e.g. the list of users.
- `MODULE-8` **A module can have an off switch.** An administrator turns the module on or off with it, on all nodes. A
  module without it is always on. A module that is off keeps its data, does no work, and answers only requests for its
  health and its configuration. The key-value store (`DATA-4`) has the off switch at `modules/<type>/<id>/enabled`, not
  in the object with the configuration (`SETTINGS-1`). An off switch that is not stored has its default. (RULE-5[OK])
- `MODULE-9` **Only administrators manage modules.** Only an administrator reads or changes the configuration of a module
  (`MODULE-6`), and sees its health (`MODULE-4`), its navigation entry and its page (`MODULE-7`). A new endpoint of a
  module is only for administrators, unless its permission is given to another role.
- `MODULE-10` **A module describes its parameters.** A parameter is a value of one node that is set on the command line
  when the node starts. The module describes the name of each parameter and checks its value. The name on the command
  line starts with the type of the module, thus it never equals the name of another module's parameter. A parameter is
  never secret, because other processes can see it.
