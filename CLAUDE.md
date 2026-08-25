# blcks

Multi-project Gradle build:

- `blcks-controller` - Spring Boot (Kotlin) REST API; `dockerBuild` packages it as the `blcks-controller` image (`mise dev:controller:build`).
- `blcks-model` - jOOQ data model/repositories; codegen applies the Liquibase changelog to the local Postgres `jooq` database (localhost:5432, from `mise env:local:clean-start`).
- `blcks-frontend` - Angular app; API client generated from the controller's OpenAPI spec.
- `blcks-theme` - design system (npm package `blcks-theme`): tokens, Bootstrap overrides, custom components. Consumed by the frontend and the Keycloak theme as a `file:` dependency.
- `blcks-keycloak` - Kotlin library for the Keycloak admin API (`KeycloakManager`, `KeycloakConfig`); the controller imports `KeycloakConfig` for the beans.
- `blcks-keycloak-theme` - Keycloakify (Angular) login theme; `dockerBuild` bakes it into the `blcks-keycloak` image (`mise dev:keycloak:build`), preview via `mise dev:keycloak:storybook`.

## Naming

- **Everything is `blcks`**: module dirs, npm/Angular `name` fields, artifacts, and runtime identifiers - Keycloak realm, client ids, images, database, compose project (`blcks-local`), email domain (`blcks.local`).
- **Except the JVM package and Gradle group, which stay `de.solidblocks`**: `blcks-model` holds `src/main/kotlin/de/solidblocks/…`, and `buildSrc` plugin ids stay `de.solidblocks.*-conventions`. Renaming those is a separate change.

## Architecture

- Every business entity is owned by a `<Entity>Service` in `blcks-controller`; all its business logic and orchestration lives there.
- A `<Entity>Service` is the **only** code that talks to its own `<Entity>Repository`. Controllers and seeders go through the service.
- A `<Entity>Service` **never** touches another entity's repository - it depends on that entity's service (`EnvironmentService` calls `TenantService`, not `TenantsRepository`), so each entity's invariants stay in one place.
- Secrets cross the model boundary only as `EncryptedSecret`; services own encryption and key handling, repositories never see plaintext.
- **Every stored file goes through `BinaryStorage`, addressed by a `BlobPath`** - no `java.nio.file` writing, no path built from a configured root, no path stored in the database. `BlobPath` makes tenant separation part of the type, and an address derived from the owning entities cannot drift from where the bytes are.
  - Exception: **scratch handed to an external process** that needs a real path (`AnsibleRolesProvisioner`'s temp inventory; `LibvirtWrapper`'s domain XML, cloud-init seeds and images). Throwaway, never tenant data, never outlives the call.
- **Where a byte goes on a machine is decided by the storage layout in [ARCHITECTURE.md](ARCHITECTURE.md)** - the `/storage/<type>/{data,backup}` roots, the tenant/environment/service path and the overwrite guarantees that come with them. Paths are derived in `ModelConstants` and passed to a role, never assembled at a call site.
- Entity names are immutable, set on create only. Repositories must not expose `name` in an update path, and update DTOs must not carry one.
- Classes owning an external system are `<System>Manager` (e.g. `KeycloakManager`), not `*Service`; they are the only code touching that system's client.
- REST DTOs are `<Type>Request` / `<Type>Response`, in the web layer next to their controller. They are wire format only, and must **never** be referenced by a service, a manager or the model - controllers translate both ways.
- Required `<Type>Request` attributes are non-nullable; only genuinely optional inputs are nullable.
- **A reference from the frontend is the entity's id, never its name**: a `UUID` in the request, and the `<Type>Response` it came from exposes that `id`. Names are for display. Name lookups stay where a human types one - the admin API and `blcks-admin-cli`.
- **The controller turns a raw `UUID` into a typed `<Entity>Id`** (`ServerTypeId(request.serverType)`); services and managers take only the typed id.
- **An id, a resource id and a name are always carried in their wrapper class** - `TenantResourceId`, not `tenantResourceId: String`. `String`/`UUID` appear only at the wire, the database row and the point of rendering; unwrap with `.id`/`.uuid`/`.name` in the line that uses the value, never to pass it on. See [docs/adr/ADR-001-entity-types.md](docs/adr/ADR-001-entity-types.md).
- **Every name derived from an entity is derived in `ModelConstants`** - `serverName(...)`, `resourceGroupName(<entity>)` - never at the call site, **prefixes included**. These names are identities the provisioner reconciles against and the provider account is keyed by, so a name half-built in one place and finished in another drifts.

### Frontend patterns

- Reusable UI shells live in `blcks-frontend/src/app/shared` and are imported via its index; each gets a dev-only story page under `/stories/*` (see `app.routes.ts`) with a Playwright spec in `e2e/`.
- Entity view pages open with `app-entity-overview-panel`: name plus status/health as colored text (`statusColor`/`healthColor` pipes), then created/updated metadata. Empty values render as `-` throughout the frontend. List pages use `app-resource-list-page` with the same pipes.

### Logging

- **Name an entity in a log line with `${entity.logText()}`**, never by hand from its parts. It already says the kind, so write `"${takeout.logText()} finished"`, not `"takeout ${takeout.logText()} finished"`. This covers `logger.*`, the provisioner's `LogContext`, and the `activityLogService.log` / `ActivityLogMessage` entries users read. With no entity at hand - a failed lookup, an id from a request - log the id as it is.
- **Every entity implements `logText()`, and only leaves do**: an intermediate type cannot know the kind of the thing it will end up being. It writes its kind, then the best handle it has - **name** (`NamedEntity`), else **resource id** (`ResourceEntity`), else **uuid**. So `override fun logText() = "service '${name.name}'"`. A reference says the same word its entity does.
- `EntityId` and the three `*EntityReference` bases are **sealed**: a closed vocabulary, so an id or reference standing for nothing in particular cannot be conjured at a call site. An id whose kind is genuinely unknown - one read off a request path - is `AnyEntityId`.
- A sealed class's subclasses share its package, so **every concrete reference lives in `de.solidblocks.cloud.model.references`**, not beside its entity. `LogTextTest` renders every implementation as one overview and fails when an entity is added without one.

## Code style

- No comments in generated code; sparse comments in hand-written code, only where intent isn't obvious.
- Formatting is enforced: `mise format` runs Spotless (ktlint, 4-space, pinned in the root `.editorconfig`) over Kotlin/`*.gradle.kts` and Prettier over the Angular/TS projects. `./gradlew check` runs `spotlessCheck`, so format before committing.

## Testing

- JUnit 5 with Testcontainers. Assertions: [Kotest](https://kotest.io/docs/assertions/assertions.html) only - no AssertJ, JUnit `Assertions` or `kotlin.test`.
- Name `@Test` methods in backticked natural language (`` `addUser persists the user` ``), not camelCase; lifecycle and helper methods keep normal identifiers. Frontend vitest/Playwright specs use natural `it('…')` descriptions.
- Tests needing infrastructure beyond Postgres - Playwright e2e (`blcks-e2e`) and qemu/libvirt VM tests - are `@Tag("integration")` and excluded from `test`/`check` (opt in with `-PincludeIntegration` or `TEST_INCLUDE_INTEGRATION=1`, wired in `buildSrc`). **Never run integration-tagged tests to verify changes**; use the unit/repository/service tests.

## Build & environment

Tooling (JDK, Node, …) comes from [mise](https://mise.jdx.dev/); run `eval "$(mise activate zsh)"` before building. Start/stop the local stack with `mise env:local:clean-start` / `mise env:local:clean` rather than `docker compose`.

The deployed environments are `mise env:dev:create` / `mise env:prod:create` - terraform, then the ansible playbook. What they need beforehand and what has to happen afterwards is in [environments/README.md](environments/README.md).

A task building a container image is named **`dockerBuild`** (per module) and always depends on `assemble` - never the reverse. It is **never** hung off `compileKotlin`, `assemble`, `build` or `check`: the IDE runs those on every build and a `docker build` there makes editing crawl. Image builds are triggered explicitly from mise - `dev:<module>:build` runs `dockerBuild` where the module has one, `assemble` otherwise.
