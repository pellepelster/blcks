# Architecture

## Naming

The words for the things blcks holds - tenant, service, deployment - are in
[doc/GLOSSARY.md](doc/GLOSSARY.md). This section is about the names of classes.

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
builds**, so the shape and the one way to fill it stay together.

It maps and nothing else: what needs a lookup is looked up by the caller and passed
in - a conversion that holds a service can only live where that service is injected.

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

The [storage layout](doc/STORAGE.md) depends on this: a path segment is a resource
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

Every byte a machine keeps on disk lives at a path derived in `ModelConstants` and
handed to a role finished - never assembled at a call site, never built from anything
a human can change. The roots, the path shapes, and what a role may still join are in
[doc/STORAGE.md](doc/STORAGE.md).

## Frontend

The frontend sends ids and shows names; a request it makes is loading, failed or
answered, and the page shows which - a failed list is an alert, never an empty
table. The helpers that own those states, the order a page renders them in, and
what a repeated request must not do are in [doc/FRONTEND.md](doc/FRONTEND.md).
