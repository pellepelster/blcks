# Architecture

## Naming

**Everything is `blcks`** - module dirs, npm/Angular `name` fields, artifacts, and
runtime identifiers: Keycloak realm, client ids, images, database, compose project
(`blcks-local`), email domain (`blcks.local`).

**Except the JVM package and Gradle group, which stay `de.solidblocks`** -
`blcks-model` holds `src/main/kotlin/de/solidblocks/…`, `buildSrc` plugin ids stay
`de.solidblocks.*-conventions`. Renaming those is a separate change.

The kind of a class is in its name. What each may do is in CLAUDE.md, beside the
layering it belongs to.

| Name                                       | Is                                                                       |
| ------------------------------------------ | ------------------------------------------------------------------------ |
| `<Entity>Service`                          | owns a business entity; the only code talking to its `<Entity>Repository` |
| `<Entity>Repository`                       | the entity's rows, and nothing above them                                |
| `<System>Manager`, never `*Service`        | owns an external system; the only code touching its client               |
| `<Type>Request` / `<Type>Response`         | REST DTOs, wire format only, never referenced by a service or the model  |
| `<Entity>Id`, `<Entity>ResourceId`, `<Entity>Name` | how an entity is identified - see [Entity types](#entity-types)  |

Entity names are **immutable**, set on create only: repositories must not expose
`name` in an update path, and update DTOs must not carry one.

**Every name derived from an entity is derived in `ModelConstants`** -
`serverName(...)`, `resourceGroupName(<entity>)` - never at the call site,
prefixes included. These are the identities the provisioner reconciles against, so
a name half-built in one place and finished in another drifts.

A name is for display and for where a human types one. What the frontend sends,
and what a path is keyed by, is the id.

## Response conversion

**A `toResponse()` is declared in the file that declares the `<Type>Response` it
builds**, not in the controller that calls it. The wire shape and the one way to
fill it are then in one file: a new attribute is added and filled in the same
place, and a second controller that answers the same type gets the conversion that
is already there instead of writing a second one.

A conversion maps and does nothing else. It takes the entity, and the values it
cannot read from the entity, as parameters. What must be looked up first - a stored
configuration, a related entity, a value only a service can calculate - is looked up
by the caller and given to the conversion. A conversion that holds a service can
only live where that service is injected, which is the controller, and that is what
puts the mapping away from the class it fills.

The receiver tells which conversion applies, so one entity can have a conversion for
each response type that shows it - `ServiceEntity` has one for `ServiceResponse`,
one for `JavaSpringResponse` and one for `PageResponse`, each in its own file.

## Entity types

**An entity's id, resource id and name are always carried in their wrapper class.
`String` and `UUID` appear only where the value enters or leaves the system.**

Every entity is identified three ways:

| Type                 | Is                                                                                                                        |
| -------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| `<Entity>Id`         | the primary key                                                                                                           |
| `<Entity>ResourceId` | the short generated id it is known by outside the database - in paths, log stream labels, machine tokens, role variables  |
| `<Entity>Name`       | what a human typed, constrained because names appear verbatim in `srn:` permission strings                                |

All three are text or a UUID underneath, so carried raw they are one type to the
compiler: a tenant's resource id and a service's are both `String`, and so is a name.
Nothing stops one being passed where another is expected, and the failure is silent -
a query filters on an id that names nothing and returns empty, a path is built under
the wrong entity, a token is minted for the wrong machine, each reading as "no
results" or "wrong directory" long after the call that mixed them up. Argument order
is the usual way in: `f(tenantResourceId, serviceResourceId)` type-checks with the
arguments swapped, and a rename that reorders parameters silently rewires every
caller.

Services, managers, repositories, role wrappers and every helper between them take
`TenantResourceId`, not `tenantResourceId: String`. Genuinely generic helpers take
the shared base - `EntityResourceId`, `EntityId`, `EntityName` - which still keeps
the three families apart.

Unwrap with `.id` / `.uuid` / `.name` in the line that uses the value, never in the
call that passes it on. Raw values are correct in four places:

- **REST DTOs** - the controller wraps immediately, `ServerTypeId(request.serverType)`.
- **The database row** - a repository wraps a column reading, writes `resourceId.id`.
- **Generated values** - `newResourceId()` does not know the kind; its caller names
  it at once, `ServerResourceId(newResourceId())`.
- **Rendered output** - a path segment, log line, query string or role variable,
  unwrapped where it is written.

The cost is a wrapper at the boundary and an unwrap at the point of use. That is the
whole cost, and it buys a class of bug that otherwise has no failing test: the
compiler catches at the call site what used to surface in production as an empty
result, and `.id` / `.uuid` marks exactly where a value stops being an entity
reference and becomes text, so the places worth auditing are the places those calls
appear.

The [storage layout](#storage-layout) depends on this: a path segment is a resource
id, and the type is what guarantees it is the id of the entity the path claims it
belongs to.

## One tenant per row

A row that reaches a tenant by more than one path - a deployment through its
environment and through its service's resource group, a domain through its own tenant
and through the service it serves - carries a `tenant` column of its own, and each
path is a composite foreign key back to `(<parent>, tenant)`. The column is a
constraint carrier, not a second source: a repository copies it from the parent on
create, and the keys make a row that names two tenants impossible to write. No read
has to defend against one, so a query joins `tenants` once, and a check in the
repository says why before the key refuses.

The same goes for a name: unique inside its parent, as an index, never only in the
code that creates it.

## Storage layout

Every byte a machine keeps on disk lives at a path this layout derives. A path is
never assembled at a call site, and never built from anything a human can change.

### Roots

A machine has at most two storage types, mounted at `/storage/<type>`. Nothing is
stored at `/storage` itself.

| Type     | Is                                                       |
| -------- | -------------------------------------------------------- |
| `local`  | attached to the machine; lives and dies with it           |
| `volume` | attached over the network; survives, and can be moved     |

Each carries exactly two roots:

```
/storage/<type>/data      live data - what a service reads and writes while it runs
/storage/<type>/backup    backup repositories - what a restore reads
```

They never overlap, so no single wrong segment points a restore at live data. Both
carry the same structure underneath: a repository's path is its data's path with
the root swapped. A repository is a backup whatever it belongs to - pgBackRest,
restic and the volume snapshot all live below `backup`.

### Paths

```
/storage/<type>/data/<data type>                                     platform's own
/storage/<type>/data/tenants/<t>                                     a tenant's
/storage/<type>/data/tenants/<t>/services/<s>/<data type>            a service's own files
/storage/<type>/data/tenants/<t>/environments/<e>/services/<s>/<dt>  a deployment's, on a machine

/storage/volume/data/caddy          e.g. the ingress caddy's certificates, config and logs
/storage/volume/data/postgresql     e.g. the controller's own database
```

Each owning entity contributes two segments: the plural of its kind (`tenants`,
`services`, `environments`, `deployments`, `servers`) then its **own** resource id,
outermost first. Never a composite - `environmentResourceId` renders
`<tenant>-<environment>` for the provider account, but a path segment uses the bare
id, or two spellings of one path would exist.

Which entities appear follows from the context, not from preference:

- **On a machine** the data belongs to a deployment, which names an environment and
  a service, so both appear.
- **In the blob store** a service's own files belong to it across every deployment,
  and no environment appears. A service is not scoped to an environment - it is
  owned by a resource group under a tenant, and an environment reaches it only
  through a deployment.
- Data owned by a tenant and nothing smaller stops at the tenant directory.

The last segment is always the **data type**, owned exclusively by one subsystem, so
two subsystems of one service never share a directory:

```
/storage/local/data/tenants/<t>/environments/<e>/services/<s>/postgresql
/storage/local/backup/tenants/<t>/environments/<e>/services/<s>/pgbackrest
```

### Why data cannot be overwritten by accident

The layout is the guard, not the code using it. Each rule removes one way two
things end up at one path:

- **Every segment is a resource id, never a name.** A name is unique only inside its
  parent and can be taken again by a new entity once the old one is gone.
- **A path is complete or it is not used.** No prefix of a data directory is itself
  a data directory.
- **Every path is derived in one place** - `ModelConstants`, then the role variable
  it is passed in.
- **Nothing writes to `/storage/<type>` unless the intended filesystem is mounted
  there.** A volume that failed to mount fails the run rather than filling the local
  disk with data the next successful mount hides.
- **Created, never replaced.** A filesystem only on a device that has none; a data
  directory only if absent. Provisioning adds and updates, it does not remove.
- **Initialising into a non-empty data directory fails.** A database initialises
  into an empty directory or not at all.

### Every role takes a finished path

An ansible role receives absolute paths and joins nothing. It never learns a
tenant, environment or service id in order to build a path from it, and declares no
default for a path data goes to - a default is a path built inside the role.

A path variable a role stores data under is **required**, and the caller passes what
`ModelConstants` derived. `vector_service_data_dir` is the shape to copy: the role
gets the resource ids because it labels log records with them, and the directory
separately, already finished.

This holds for the roots themselves: `storage_volume_dir` and `storage_local_dir`
are required, and `StorageRole` defaults them from `StorageConstants`. A default in
the role would put the two roots in the role's own file as well as in the constants
every path below them is derived from, and the machine's roots and those paths would
then agree only for as long as nobody edited one of them.

The same holds for a device a role mounts: `storage_volume_device` is required, and
the caller resolves it from the machine. Nothing a role needs is optional because it
happens to be knowable only late - `AnsibleRoles` takes a block that assembles its
roles when they are applied, so what only the running machine knows is looked up
there instead of leaving a hole for someone downstream to fill.

Two things a role may still do:

- **Name a location that is not ours to place** - `/etc/vector`, `/opt/<id>`,
  `/etc/postgresql/<version>/<instance>` - where the software or the FHS decides.
  No tenant data goes there.
- **Descend below the path it was given**, as long as what it appends is its own
  invariant and not an entity's identity. The postgres role appends
  `<instance id>/<version>`: a cluster restores only into its own major version, and
  two instances must not share a directory.

### Where a path comes from

`ModelConstants` is the only place a storage path is assembled - typed entity ids
in, finished absolute path out.

The directory names, the single rendering of the tenant chain, and the two storage
roots live in `StorageConstants` in `blcks-base`, the common parent of the model, the
blob store and the ansible roles. The roots are there rather than in `ModelConstants`
because `StorageRole` has to be given the root it prepares and cannot reach the model.
Two implementations of one layout can disagree, and a disagreement puts a reader at a
path the writer never wrote to.

Load-bearing today: the directory caddy serves a page from is
`ModelConstants.pageDataDir`, built from the segments the page's own `BlobPath` is
built from - so the web server is rooted at the directory the storage writes to by
construction, not by two pieces of code agreeing to stay in step.
