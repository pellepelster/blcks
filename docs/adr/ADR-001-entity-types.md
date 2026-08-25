# ADR-001: An entity is identified by a type, never by a String

Status: accepted

## Context

Every entity is identified three ways, all text or a UUID underneath:
`<Entity>Id` (the primary key), `<Entity>ResourceId` (the short generated id it is
known by outside the database - in paths, log stream labels, machine tokens, role
variables) and `<Entity>Name` (what a human typed, constrained because names appear
verbatim in `srn:` permission strings).

Carried as `String` and `UUID` these are all one type to the compiler. A tenant's
resource id and a service's are both `String`; so are a name and an id. Nothing
stops one being passed where another is expected, and the failure is silent: a
query filters on an id that names nothing and returns empty, a path is built under
the wrong entity, a token is minted for the wrong machine - each reading as "no
results" or "wrong directory" long after the call that mixed them up.

Argument order is the usual way in. `f(tenantResourceId, serviceResourceId)`
type-checks with the arguments swapped, and a rename that reorders parameters
silently rewires every caller.

## Decision

**An entity's id, resource id and name are always carried in their wrapper class.
`String` and `UUID` appear only where the value enters or leaves the system.**

Services, managers, repositories, role wrappers and every helper between them take
`TenantResourceId`, not `tenantResourceId: String`. Genuinely generic functions take
the shared base - `EntityResourceId`, `EntityId`, `EntityName` - which still separates
the three families. Unwrapping with `.id` / `.uuid` / `.name` belongs in the line
that renders the query, path or variable, not in the call that passes the value on.

Raw values are correct at four boundaries: **REST DTOs** (wire format, wrapped by the
controller at once), **the database row** (a repository wraps reading, writes
`resourceId.id`), **generated values** (`newResourceId()` does not know the kind; its
caller names it immediately) and **rendered output**.

## Consequences

A parameter list is checked. `pageRoot(tenantResourceId, serviceResourceId)` cannot
be called with the two swapped, nor handed a name that happens to be a `String` - the
compiler catches at the call site what used to surface in production as an empty
result.

Signatures document themselves, and `.id` / `.uuid` marks exactly where a value stops
being an entity reference and becomes text, so the places worth auditing are the
places those calls appear.

The cost is a wrapper at the boundary and an unwrap at the point of use. That is the
whole cost, and it buys a class of bug that otherwise has no failing test.

## Related

- **The standing rule is in [ARCHITECTURE.md](../../ARCHITECTURE.md#entity-types)** -
  read that while writing code. This record keeps the reasoning and the alternative,
  so the cost can be weighed again if it stops being worth paying.
- The [storage layout](../../ARCHITECTURE.md#storage-layout) depends on it: a path
  segment is a resource id, and the type is what guarantees it is the id of the
  entity the path claims it belongs to.
