# Architecture

## Naming

### The project

- **Everything is `blcks`**: module dirs, npm/Angular `name` fields, artifacts, and
  runtime identifiers - Keycloak realm, client ids, images, database, compose
  project (`blcks-local`), email domain (`blcks.local`).
- **Except the JVM package and Gradle group, which stay `de.solidblocks`**:
  `blcks-model` holds `src/main/kotlin/de/solidblocks/…`, and `buildSrc` plugin ids
  stay `de.solidblocks.*-conventions`. Renaming those is a separate change.

### What a type is called

The kind of a class is in its name, so what it may do is legible before it is
opened. The rules those names stand for are in CLAUDE.md, beside the layering
they belong to.

- **`<Entity>Service`** - owns a business entity, and the only code that talks to
  its own `<Entity>Repository`.
- **`<Entity>Repository`** - the entity's rows, and nothing above them.
- **`<System>Manager`** (e.g. `KeycloakManager`), never `*Service` - owns an
  external system and is the only code touching that system's client.
- **`<Type>Request` / `<Type>Response`** - REST DTOs, in the web layer next to
  their controller. They are wire format only, and must **never** be referenced by
  a service, a manager or the model; controllers translate both ways.
- **`<Entity>Id`, `<Entity>ResourceId`, `<Entity>Name`** - how an entity is
  identified. Always carried in the wrapper, never as `String` or `UUID` - see
  [Entity types](#entity-types) below.

### What an entity is called

- **Entity names are immutable, set on create only.** Repositories must not expose
  `name` in an update path, and update DTOs must not carry one.
- **Every name derived from an entity is derived in `ModelConstants`** -
  `serverName(...)`, `resourceGroupName(<entity>)` - never at the call site,
  **prefixes included**. These names are identities the provisioner reconciles
  against and the provider account is keyed by, so a name half-built in one place
  and finished in another drifts.
- A name is for display and for the places a human types one. What the frontend
  sends, and what a path is keyed by, is the id.

## Entity types

**An entity's id, resource id and name are always carried in their wrapper class.
`String` and `UUID` appear only where the value enters or leaves the system.**

Carried as text, all three are the same type to the compiler: a tenant's resource
id and a service's, an id and a name. Nothing stops one being passed where another
is expected, and nothing fails loudly when it is - a query filters on an id that
names nothing and returns empty, a path is built under the wrong entity, a token is
minted for the wrong machine. `f(tenantResourceId, serviceResourceId)` type-checks
with the arguments swapped.

So services, managers, repositories, role wrappers and every helper between them
take `TenantResourceId`, not `tenantResourceId: String`; `ServiceId`, not a `UUID`.
Where a function is genuinely generic over kinds it takes the shared base -
`EntityResourceId`, `EntityId`, `EntityName` - which still keeps the three families
apart from each other and from unrelated text.

Unwrap with `.id` / `.uuid` / `.name` in the line that uses the value, never in the
call that passes it on. The four places a raw value is correct:

- **REST DTOs.** A `<Type>Request` / `<Type>Response` is wire format and carries
  what a client sent. The controller wraps it immediately -
  `ServerTypeId(request.serverType)` - and services and managers only ever see the
  typed id.
- **The database row.** A repository wraps a column as it builds the entity, and
  writes `resourceId.id`. Rows are text, entities are typed.
- **Generated values.** `ModelConstants.newResourceId()` returns raw text because
  it does not know the kind; its caller names the kind at once -
  `ServerResourceId(newResourceId())`.
- **Rendered output.** A path segment, a log line, a query string, an ansible role
  variable - unwrapped where it is written, having been carried as a type to get
  there.

The reasoning, and the alternative it was chosen over, is in
[ADR-001](docs/adr/ADR-001-entity-types.md).

## Storage layout

Every byte a blcks-managed machine keeps on disk lives at a path this layout
derives. A path is never assembled at the call site, and never built from
anything a human can change.

### Storage types

A machine has at most two storage types, and the type is the first thing a path
says:

- **`local`** - storage attached to the machine itself. It lives and dies with
  the machine.
- **`volume`** - storage attached over the network. It survives the machine and
  can be moved to its replacement.

Each type is mounted at `/storage/<type>`, so `/storage/local` and
`/storage/volume`. A machine that has only one of them has only that mount
point. Nothing is stored at `/storage` itself.

### The two roots below a mount point

```
/storage/<type>/data      live data - what a service reads and writes while it runs
/storage/<type>/backup    backup repositories - what a restore reads
```

They never overlap. A tool that restores reads below `backup` and writes below
`data`; a tool that backs up reads below `data` and writes below `backup`.
Neither can be pointed at the other's tree by getting one path segment wrong,
because they do not share a parent below the mount point.

A repository is a backup, whatever entity it belongs to: pgBackRest, restic and
the volume snapshot all live below `backup`, never below `data`. The two roots
carry the same structure underneath, so a repository's path is its data's path
with the root swapped - which is exactly what a restore has to get right.

### Data that belongs to no tenant

Data owned by the platform itself is filed by what wrote it:

```
/storage/<type>/data/<data type>
```

for example, on the controller:

```
/storage/volume/data/caddy          the ingress caddy's certificates, config and logs
/storage/volume/data/postgresql     the controller's own database
```

### Data that belongs to a tenant

Tenant data starts at the tenant and descends through whatever else owns it. Each
owning entity contributes two segments - the plural of its kind, then its
**resource id**:

```
/storage/<type>/data/tenants/<tenant resource id>
/storage/<type>/data/tenants/<tenant resource id>/services/<service resource id>
/storage/<type>/data/tenants/<tenant resource id>/environments/<environment resource id>/services/<service resource id>
```

Entities nest outermost first, so an environment precedes the service inside it.

The kind segment is always plural - `tenants`, `services`, `environments`,
`deployments`, `servers` - so a directory holding many of one kind reads as what
it is, and a new kind needs no decision about how to spell it.

Which entities appear is decided by the context the data comes from, not by
preference:

- **On a machine**, data always belongs to a *deployment*, and a deployment names
  both an environment and a service. Both appear:
  `/storage/<type>/data/tenants/<t>/environments/<e>/services/<s>/<data type>`.
- **In the controller's blob store**, a service's own files - its artifacts, the
  content it serves - belong to the service across every deployment of it. There
  is no deployment to take an environment from, and none appears:
  `/storage/<type>/data/tenants/<t>/services/<s>/<data type>`.
- Data owned by a tenant and nothing smaller stops at the tenant directory.

A service is not itself scoped to an environment - it is owned by a resource
group under a tenant, and an environment reaches it only through a deployment. So
the environment segment comes from the deployment that put the data on the
machine, never from the service.

An entity's resource id is its **own**, never a composite built from its parents.
`environmentResourceId` renders `<tenant>-<environment>` for the provider account
an environment is keyed by; a path segment uses the bare id, because the tenant
is already a segment and repeating it would let two spellings of one path exist.

This is exactly what `BlobPath` renders - tenant, then a `<kind>/<resource id>`
pair per owning entity, then the segments below. The layout on a machine and the
layout in the blob store are one layout, and there is nothing to keep in sync
between them.

### The last segment is always the data type

Whatever the context, the directory that finally holds bytes is named after the
kind of data in it, and nothing else is written beside it:

```
/storage/local/data/tenants/<t>/environments/<e>/services/<s>/postgresql
/storage/local/backup/tenants/<t>/environments/<e>/services/<s>/pgbackrest
```

A subsystem owns its data type directory exclusively. Two subsystems of one
service never share a directory, so neither can write over the other's files
whatever it names them.

### Why data cannot be overwritten by accident

The layout is the guard, not the code that uses it. Each rule below removes one
way two different things can end up at one path:

- **Every segment is a resource id, never a name.** A resource id is unique on
  its own and means nothing outside the system. A name is unique only inside its
  parent, is chosen by a human, and a new entity can take the name a deleted one
  had - which would put it straight on top of the old entity's bytes.
- **A path is complete or it is not used.** Tenant, environment, service and
  data type all appear. No prefix of a data directory is itself a data
  directory, so an entity's directory is never the place another entity's bytes
  go.
- **Every path is derived in one place** - `ModelConstants` on the controller,
  and the role variable it is passed in on the machine. A path half-built in one
  place and finished in another drifts, and the drifted one points at somebody
  else's data.
- **Nothing writes to `/storage/<type>` unless the intended filesystem is
  mounted there.** A volume that failed to mount must fail the run, never fill
  the machine's local disk with data that then shadows the volume on the next
  boot.
- **A filesystem is created only on a device that has none**, and a data
  directory is only ever created, never replaced. Provisioning adds and updates;
  it does not remove. Deleting tenant data is an explicit operation of its own.
- **An initialisation that would write into a non-empty data directory fails.**
  A database initialises into an empty directory or not at all.

### Every role takes a finished path

An ansible role receives absolute paths and joins nothing. It never learns a
tenant, environment or service id in order to build a path out of it, and it
declares no default for a path that data goes to - a default is a path built
inside the role, which is the thing this rule exists to prevent.

So a path variable a role stores data under is **required**, and the caller
passes what `ModelConstants` derived. `vector_service_data_dir` is the shape to
copy: the role is handed the resource ids because it labels every log record
with them, and it is handed the directory separately, already finished, because
joining those ids into a path is not its job.

A role may still name a directory that is not ours to place - `/etc/vector`,
`/opt/<id>`, `/etc/postgresql/<version>/<instance>` - where the software it
installs, or the FHS, decides where the thing lives. Those are locations, not
storage: no tenant data goes to them.

Where a role has to descend below the path it was given, it may, as long as what
it appends is its own invariant rather than an entity's identity. The postgres
role appends `<instance id>/<version>` to the base data directory it receives,
because a cluster only restores into its own major version and two instances on
one host must not share a directory.

### Where a path comes from

`ModelConstants` is the only place a storage path is assembled. It takes typed
entity ids and returns a finished absolute path; nothing else concatenates one.

The directory names it spells paths with, and the single rendering of the tenant
chain, live in `StorageConstants` in `blcks-base` - the common parent of the
model and the blob store, which both have to name the same directories. Two
implementations of one layout can disagree, and a disagreement puts a reader at a
path the writer never wrote to. `BinaryStorage` addresses stored files by
`BlobPath`, which renders through that same function, so a blob and the file a
role writes for the same entities cannot end up under different names.

The one place this is load-bearing today: the directory caddy serves a page from
is `ModelConstants.pageDataDir`, built from the segments the page's own `BlobPath`
is built from. The web server is rooted at the directory the storage writes to by
construction, not by two pieces of code agreeing to stay in step.
