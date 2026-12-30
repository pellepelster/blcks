# Modules

What the modules of a node have in common. The rules of this document have the prefix `MODULE`.

- `MODULE-1` **Each module has a type.** The type says what kind of module it is, e.g. `cluster`, and conforms to
  `NAMING-1`. Different kinds of modules never have the same type. The type never changes, because the stored data of
  the module is found by it. The type of a deleted kind of module is never used again.
- `MODULE-2` **Each module has an id.** The id is `default`, unless the module sets a different one, and conforms to
  `NAMING-1`. No two modules of a node have the same type and the same id. The id never changes, because the stored
  data of the module is found by it.
- `MODULE-3` **A module uses only its own directory.** A module stores all its data below
  `<controller data directory>/modules/<type>/<id>/`. It gets the data of another module only through that module.
  Only the module that manages the data directory counts the files of other modules and their sizes, but it never
  opens these files.
- `MODULE-4` **Each module reports its health.** The health is `healthy`, `degraded` or `unavailable`. A module can
  add details, but never a secret or stored content. The health of a node is the worst health of its modules.
- `MODULE-5` **The API path names the module.** All API endpoints of a module are below `/v1/<group>/<type>/<id>/`.
  Modules that do the same task in different ways have the same group, e.g. `/v1/login/admin-token/begin`. The path
  has no group if the module has none, and no id if the id is `default`, e.g. `/v1/grocery/lists`. Endpoints that are
  only for administrators are below `admin` in the path of the module, e.g. `/v1/cluster/admin/status`, or below
  `/v1/admin/` if they belong to no module. No other endpoint is there. Groups, types and ids are never `admin` and
  never equal to another part at the same place in a path, thus each path belongs to only one module.
- `MODULE-6` **A module describes its configuration.** The configuration has the values that an administrator can change
  while the node runs, e.g. an API key. The module describes the name, the type, the default and the limits of each
  value. The values are the same on all nodes, and a module gets only its own. The API has them at `admin/configuration`
  below the path of the module, and all descriptions at `/v1/admin/configuration`. A secret value is never shown or
  logged.
- `MODULE-7` **Each module has a navigation entry.** The entry has the display name of the module and opens a page with
  its health and its configuration. Modules with the same type and the same id on different nodes have one entry
  together. The console makes the entry and the page from what the module describes, thus a new module needs no change
  to the console. A module that manages its own data can have one more tab on its page, e.g. the list of users.
- `MODULE-8` **A module can have an off switch.** This setting turns the module on or off on all nodes. A module without
  it is always on. A module that is off does no work, and answers only requests for its health and its configuration. It
  keeps its data.
- `MODULE-9` **Only administrators manage modules.** Only a login with the role of an administrator reads or changes the
  configuration of a module (`MODULE-6`), and sees its health (`MODULE-4`), its navigation entry and its page
  (`MODULE-7`). Other roles get only what a module offers to them, thus a new endpoint of a module is only for
  administrators unless its permission is given to another role.
- `MODULE-10` **A module describes its parameters.** A parameter is a value of one node that is set on the command line
  when the node starts. The module describes the name of each parameter and checks its value. The name on the command
  line starts with the type of the module, thus it never equals the name of another module's parameter. A parameter is
  never secret, because other processes can see it. A value that an administrator changes while the node runs is a part
  of the configuration (`MODULE-6`).
- `MODULE-15` **The off switch has its own key.** An administrator turns each module that has an off switch (`MODULE-8`)
  on or off. The key-value store (`DATA-4`) has the off switch at `modules/<type>/<id>/enabled`, not in the object with
  the configuration (`SETTINGS-1`). An off switch that is not stored has its default.
