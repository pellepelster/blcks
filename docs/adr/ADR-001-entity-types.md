# ADR-001: An entity is identified by a type, never by a String

Status: accepted

## Context

Every entity in blcks is identified three ways, and all three are text or a UUID
underneath:

- **`<Entity>Id`** - the primary key, a `UUID`.
- **`<Entity>ResourceId`** - the short generated id an entity is known by outside
  the database: it appears in paths, in log stream labels, in machine tokens and
  in role variables.
- **`<Entity>Name`** - what a human typed. It is constrained, because names appear
  verbatim in `srn:` permission strings and a name containing `:` or `*` could
  forge segments.

Carried as `String` and `UUID`, these are all the same type to the compiler. A
tenant's resource id and a service's are both `String`; so are a name and an id.
Nothing stops one being passed where the other is expected, and the failure is
silent: a query filters on an id that names nothing and returns empty, a path is
built under the wrong entity, a token is minted for the wrong machine. Every one
of those reads as "no results" or "wrong directory" long after the call that
mixed them up.

Argument order is the usual way in. `f(tenantResourceId, serviceResourceId)`
type-checks with the arguments swapped, and a rename that reorders parameters
silently rewires every caller.

## Decision

**An entity's id, resource id and name are always carried in their wrapper class.
`String` and `UUID` appear only where the value enters or leaves the system.**

- Services, managers, repositories, role wrappers and every helper between them
  take `TenantResourceId`, not `tenantResourceId: String`; `ServiceId`, not a
  `UUID`; `EnvironmentName`, not a `String`.
- The wrapper is unwrapped at the point of use and nowhere earlier - `.id`,
  `.uuid`, `.name` belong in the line that renders the query, the path or the
  variable, not in the call that passes the value along.
- Where a function is genuinely generic over kinds, it takes the shared base -
  `EntityResourceId`, `EntityId`, `EntityName` - which still separates the three
  families from each other and from unrelated text.

The boundaries where a raw value is correct, and where it stops:

- **REST DTOs.** A `<Type>Request` / `<Type>Response` is wire format. It carries
  the `UUID` or the `String` a client sent or expects. The controller wraps it
  immediately - `ServerTypeId(request.serverType)` - and services and managers
  only ever see the typed id.
- **The database row.** A repository reads a column and wraps it as it builds the
  entity; it writes `resourceId.id`. Rows are text, entities are typed.
- **Generated values.** `ModelConstants.newResourceId()` returns the raw text
  because it does not know the kind. Its caller names the kind immediately:
  `ServerResourceId(newResourceId())`.
- **Rendered output.** A path segment, a log line, a query string, an ansible
  role variable - the value is unwrapped where it is written, and the wrapper is
  what was carried to get there.

## Consequences

A parameter list is checked. `pageRoot(tenantResourceId, serviceResourceId)`
cannot be called with the two swapped, and it cannot be handed a name that
happens to be a `String`. The compiler catches at the call site what used to be
found in production as an empty result.

Signatures say what they take. A role that declares
`serverResourceId: ServerResourceId` documents itself; the same parameter as
`String` documented only its own name, which is not binding on anybody.

Boundaries become visible. `.id` and `.uuid` mark exactly where a value stops
being an entity reference and becomes text, so the places worth auditing - a
query string, a path, a token subject - are the places those calls appear.

It costs a wrapper at the boundary and an unwrap at the point of use. That is the
whole cost, and it buys a class of bug that otherwise has no failing test.

## Related

- **The standing rule lives in
  [ARCHITECTURE.md](../../ARCHITECTURE.md#entity-types)**, which is what to read
  while writing code. This record keeps the reasoning and the alternative, so the
  cost the rule imposes can be weighed again if it ever stops being worth paying.
- The storage layout in [ARCHITECTURE.md](../../ARCHITECTURE.md#storage-layout)
  depends on this: a path segment is a resource id, and it is the type that
  guarantees the segment is the id of the entity the path claims it belongs to.
