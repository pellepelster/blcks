# Code

## Naming

The words for the things blcks holds - tenant, service, deployment - are in
[doc/GLOSSARY.md](../GLOSSARY.md). This section is about the names of classes.

**Everything is `blcks`** - module dirs, npm/Angular `name` fields, artifacts, and
runtime identifiers: Keycloak realm, client ids, images, database, compose project
(`blcks-local`), email domain (`blcks.local`).

**Except the JVM package and Gradle group, which stay `de.solidblocks`** -
`blcks-model` holds `src/main/kotlin/de/solidblocks/…`, `buildSrc` plugin ids stay
`de.solidblocks.*-conventions`. Renaming those is a separate change.

The kind of a class is in its name. What each may do is in
[Architecture](#architecture) below.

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

## API endpoints

- **A post that creates an entity answers 201** and carries its `<Type>Response`; its `@ApiResponses` entry says 201
  too. A post that is an action, or is safe to repeat, keeps its own status: `connectToService` and `rotate-secrets`
  answer 200, `register/resend` answers 202, the ansible event and syft report intakes answer 204. Every put answers
  200. `ControllerConventionsTest` holds this against every controller.
- **A null field in an update request leaves the stored value alone**, whatever the field; clearing one is a posted
  empty value, not a dropped field. A posted list replaces the stored one whole.
- **An id enters a request as a `UUID`**, never as a `String` a handler parses: an unparseable one is then the
  same 400 a missing field is, answered by `ApiExceptionHandler`.
- **An endpoint's `operationId` names the verb and the thing**, because it becomes the method name in
  every generated client. A list is `list<Thing>`, never `get<Thing>s` and never a bare `list`. Where
  one read covers the tenant and another covers one entity, the wide one carries `Tenant`:
  `listTenantActivityLog` beside `listActivityLog`.
- **What belongs to one entity hangs under that entity's path**, not under a query parameter that
  names it: `/servers/{id}/sbom`, the way `/deployments/{id}/logs` and `/services/{id}/versions`
  already read. A query parameter is for narrowing or filtering a list, not for addressing.
- **The name of the handler states the convention it must follow**, because
  `ControllerConventionsTest` reads the name to find the endpoints it holds. A handler that makes an
  entity is `create`, one that replaces it is `update`, one that removes it now is `delete`, and one
  that only records a delete is `requestDeletion`. A handler that makes an entity under another name
  stands outside the guard.
- **A delete answers by what it does.** A delete that removes the row in the same call answers 204
  and no body (`artifacts`, `connect/devices`, `domains`, `services`). A delete that only records the
  request answers 200 and the entity's `<Type>Response` as it stands after the request, because a
  destroy job does the work later and the caller must see the new status
  (`deployments`, `environments`, `servers`).
- **Who may call an endpoint is the type of its principal**, and one endpoint has one type. A tenant
  reads and writes with `SolidblocksJwtPrincipal`, the admin token with `SolidblocksAdminPrincipal`,
  a machine with `SolidblocksServerPrincipal`.
- **An endpoint a machine posts to is `@Hidden`**, answers 204, and carries no `operationId`: it is
  not in the published spec, so no client is generated for it and there is no method to name. The
  ansible event and the two syft report intakes are the whole set.
- **The class mapping carries `/api/v1` and the media type, and nothing more.** The rest of the path
  belongs to the method, where a reader finds the whole path in one line:
  `@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])`.
- **One path segment holds one kind of value.** `{id}` is the `UUID` of an entity, in every path that
  has it. A segment that selects a kind of service, and not one service, is a literal
  (`/services/java-spring`), never a variable in the position an id has.
- **The tenant API is keyed by the id, the admin API by the name.** An admin types the name of a
  tenant, a provider or a server type into the CLI, and has no id to type. This is the one place
  where a path is keyed by a name.

## Paginated lists

**A list endpoint that can grow without bound answers `PagedResponse<T>`**, the one envelope in
`de.solidblocks.cloud.backend.model`. It carries `items`, `total`, `page` and `pageSize`, and the
window is called `items` because the Kotlin client generator renames a field called `entries`.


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

## Architecture

What the names in [Naming](#naming) stand for: which class may talk to which.

- A `<Entity>Service` owns its entity and is the **only** code touching its `<Entity>Repository`; controllers and
  seeders go through it.
- It **never** touches another entity's repository - `EnvironmentService` calls `TenantService`, not
  `TenantsRepository` - so invariants stay in one place.
- Secrets cross the model boundary only as `EncryptedSecret`; services own encryption and keys, repositories never see
  plaintext.
- **Every stored file goes through `BinaryStorage`, addressed by a `BlobPath`** - no `java.nio.file` writing, no path
  built from a configured root, no path stored in the database.
    - Exception: **scratch for an external process** needing a real path (`AnsibleRolesProvisioner`'s inventory;
      `LibvirtWrapper`'s domain XML, seeds and images). Throwaway, never tenant data, never outlives the call.
- Paths on a machine follow the [storage layout](STORAGE.md): derived in `ModelConstants`, passed to a role, never
  assembled at a call site.
- Required `<Type>Request` attributes are non-nullable; only genuinely optional inputs are nullable.
- **A job is a `@Component`**, so a test can inject it. Quartz does not use that bean: its job factory builds one
  instance per fire and injects the constructor.
- **The frontend references an entity by id, never name**: a `UUID` in the request, the `id` on the `<Type>Response`.
  Name lookups stay where a human types one - the admin API and `blcks-admin-cli`.

### Caches

- **The controller's local caches are declared in `CacheConfiguration`**, each with its lifetime and size. One process
  holds them, a restart loses them, and a name that is not declared there is a typo.
- **The Hetzner Cloud client keeps its reads for 60 seconds** (`HetznerApiCache`): one cache per token for the process
  (`HetznerApiCaches`), one Caffeine cache per resource family (`servers`, `volumes`, `zones`, ...) inside it, keyed by
  the request path with its query string. Hetzner allows 3600 requests per hour per token, and the diff jobs ask the
  same paths every 30 seconds. A write drops the family of its path and the families related to it (a server lists its
  volumes and networks, a load balancer its certificates) before and after its request, and keeps the rest: a server
  create keeps the server types, the ssh keys and the dns zones. A finished action drops the families of the resources
  it names. A path or a resource type the cache does not know drops everything. An action poll reads live. A change
  made outside the controller shows within 60 seconds. A cache with a zero ttl reads live, for a test that must see
  every request.

### Security headers

- **The routes of the platform's own hosts send the security headers, the routes of a tenant do not.**
  `CaddyProxyManager` sets them, because caddy answers for every host and an upstream cannot speak for the host in
  front of it. A page of a tenant is the tenant's content, and a custom domain of theirs can be moved away from the
  platform, so no declaration is made for it.
- `Strict-Transport-Security` is sent for one year and covers the names below the host. It asks for no preloading: a
  preloaded root domain is hard to take back. It is not sent when ssl is disabled, which is how the local stack runs.
- **The idp host gets that declaration and nothing else.** Keycloak sends the other headers itself and means them: its
  `no-referrer` keeps an authorization code out of the referrer, and its policy is a setting of the realm.
- **Only the console gets a `Content-Security-Policy`**, built from the scheme and the root domain of its own
  environment. The api host has none: the swagger ui it lands on needs its own inline script and style.
- The console policy and its `X-Frame-Options: SAMEORIGIN` let the console frame itself, because keycloak-js checks the
  session by loading the console's own `silent-check-sso.html` in a hidden iframe.
- **The console carries no inline script**, so its policy needs no `unsafe-inline` for scripts: the silent sso check
  is a file of its own, and the production build does not inline the critical css (`inlineCritical` in
  `angular.json`), which would add an inline handler to the stylesheet link.
- **The one third party is the Tawk.to chat widget.** `ChatWidget` adds its embed script from the bundle, not as the
  inline snippet Tawk gives, and the policy allows Tawk's hosts (`TAWK_SOURCES` in `CaddyProxyManager`), never
  `unsafe-inline` or `unsafe-eval` for scripts. The console hands Tawk nothing about the user.

### Logging

- **Name an entity with `${entity.logText()}`**, never by hand. It already says the kind:
  `"${takeout.logText()} finished"`, not `"takeout ${takeout.logText()} finished"`. Covers `logger.*`, the provisioner's
  `LogContext` and `activityLogService.log` / `ActivityLogMessage`. With no entity at hand, log the id as it is.
- **Every entity implements `logText()`, and only leaves do** - an intermediate type cannot know the kind it will end up
  being. Kind, then the best handle it has: **name** (`NamedEntity`), else **resource id** (`ResourceEntity`), else
  **uuid** - `override fun logText() = "service '${name.name}'"`. A reference says the same word its entity does.
- `EntityId` and the three `*EntityReference` bases are **sealed** - a closed vocabulary, so nothing standing for
  nothing in particular can be conjured at a call site. An id of genuinely unknown kind, one off a request path, is
  `AnyEntityId`.
- Sealed subclasses share their parent's package, so **every concrete reference lives in
  `de.solidblocks.cloud.model.references`**, not beside its entity. `LogTextTest` renders them all as one overview and
  fails when one is missing.


## Code style

* No comments in generated code; sparse comments in hand-written code, only where intent isn't obvious.
* `mise format` runs Spotless (ktlint, 4-space, pinned in the root `.editorconfig`) over Kotlin/`*.gradle.kts` and
  Prettier over the Angular/TS projects. `./gradlew check` runs `spotlessCheck`, so format before committing.

## Testing

* JUnit 5 with Testcontainers. [Kotest](https://kotest.io/docs/assertions/assertions.html) assertions only - no AssertJ,
  JUnit `Assertions` or `kotlin.test`.
* Name `@Test` methods in backticked natural language (`` `addUser persists the user` ``), not camelCase; lifecycle and
  helper methods keep normal identifiers. Frontend specs use natural `it('…')` descriptions.
* Tests needing more than Postgres - Playwright e2e (`blcks-e2e`), qemu/libvirt VM tests - are `@Tag("integration")` and
  excluded from `test`/`check` (opt in with `-PincludeIntegration` or `TEST_INCLUDE_INTEGRATION=1`). **Never run
  integration-tagged tests to verify changes**; use the unit/repository/service tests.
* Tests that make machines at Hetzner Cloud carry `@Tag("hetzner")` too, and stay excluded when the integration tests
  are included, because they bill a real account and read back through a tunnel into the dev stack. Opt in with
  `-PincludeHetzner` or `TEST_INCLUDE_HETZNER=1`, which `mise dev:controller:test:integration:hetzner` sets.
