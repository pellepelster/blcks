# blcks

Multi-project Gradle build:

- `blcks-controller` - Spring Boot (Kotlin) REST API; `dockerBuild` packages it as the `blcks-controller` image (`mise dev:controller:build`).
- `blcks-model` - jOOQ data model/repositories; codegen applies the Liquibase changelog to the local Postgres `jooq` database (localhost:5432, provisioned by `mise env:local:clean-start`).
- `blcks-frontend` - Angular app; API client generated from the controller's OpenAPI spec.
- `blcks-theme` - shared infra::provision design system (npm package `blcks-theme`): design tokens, Bootstrap variable overrides and custom components, consumed by the frontend and the Keycloak theme as a `file:` dependency; `npm run build` compiles a standalone CSS bundle for static pages.
- `blcks-keycloak` - Kotlin library for the Keycloak admin API (`KeycloakManager`, `KeycloakConfig`/`KeycloakProperties`); the controller imports `KeycloakConfig` to get the beans.
- `blcks-keycloak-theme` - Keycloakify (Angular) login theme. `dockerBuild` bakes it into the `blcks-keycloak` image (`mise dev:keycloak:build`). Preview via `mise dev:keycloak:storybook`.

## Naming

- **Everything `blcks`**: module names/dirs `blcks-*`, npm/Angular `name` fields, generated artifacts and runtime/infra identifiers - Keycloak realm, client ids (`blcks-frontend`), theme name/image (`blcks-keycloak`), controller image (`blcks-controller`), database/datasource, compose project/network (`blcks-local`), email domain (`blcks.local`), theme assets.
- **The one exception is the JVM package and Gradle group, which stay `de.solidblocks`** - module `blcks-model` holds sources under `src/main/kotlin/de/solidblocks/…`, and the `buildSrc` convention plugin ids stay `de.solidblocks.*-conventions`. Renaming those is a separate change; do not mix the two.

## Architecture

- Every business entity (`User`, `Group`, `Environment`, `Tenant`, …) is owned by a `<Entity>Service` in `blcks-controller`. All business logic and orchestration for that entity lives in its service.
- A `<Entity>Service` is the **only** code that talks to its own `<Entity>Repository` (the jOOQ repositories in `blcks-model`). Controllers, seeders and other callers go through the service, never the repository.
- A `<Entity>Service` **never** uses another entity's `<Entity>Repository` directly - it depends on that entity's `<Entity>Service` instead (e.g. `EnvironmentService` calls `TenantService`, not `TenantsRepository`). This keeps each entity's invariants in one place and avoids cross-entity coupling at the data layer.
- Secrets cross the model boundary only as `EncryptedSecret` (encrypted at rest); services own encryption, decryption and key handling - repositories never see key material or plaintext secrets.
- **Every file the controller stores goes through `BinaryStorage`, addressed by a `BlobPath`** - no `java.nio.file` writing, no path built from a configured root, no filesystem path stored in the database. `BlobPath` makes tenant separation part of the type, so a path outside a tenant's directory cannot be expressed and no caller needs its own root-escape check. The blob's address is derived from the owning entities, so a stored path can never drift from where the bytes actually are.
  - The one exception is **scratch handed to an external process** that needs a real filesystem path (e.g. `AnsibleRolesProvisioner` writing a temp inventory for the ansible binary). The same goes for `LibvirtWrapper` staging domain XML, cloud-init seeds and VM images for qemu/libvirt. That is throwaway working state, never tenant data, and never outlives the call.
- Entity names (`NamedResourceEntity.name`) are immutable: they are set on create only. Repositories must never expose `name` in an update path, and update DTOs must not carry a name.
- Classes that manage an external system (Keycloak, …) are named `<System>Manager` (e.g. `KeycloakManager`), not `*Service`. They are the only code that talks to that external system's client/SDK; services and orchestration go through the manager.
- REST API DTOs are named `<Type>Request` (request bodies) and `<Type>Response` (responses) and live in the web layer next to their controller (e.g. `register/model/`). They are a wire-format contract, nothing more.
- These `<Type>Request` / `<Type>Response` classes must **never** be referenced by an `<Entity>Service`, a `<System>Manager`, or the model. Controllers translate between DTOs and plain service inputs/outputs, so internal fields can't accidentally leak out through the API and domain logic stays decoupled from the wire format.
- In `<Type>Request` classes, attributes that are required must be declared **non-optional** (non-nullable Kotlin types); only genuinely optional inputs are nullable.

### Frontend patterns

- Reusable UI shells live in `blcks-frontend/src/app/shared` and are imported via its index; each gets a dev-only story page under `/stories/*` (see `app.routes.ts`) with a Playwright spec in `e2e/`.
- Entity view pages open with the shared overview panel (`app-entity-overview-panel`): name plus status/health as colored text (`statusColor`/`healthColor` pipes) on the first line, created/updated metadata on a second line (`-` when never updated; empty values render as `-` throughout the frontend). List pages use `app-resource-list-page`; their status/health columns use the same pipes.

## Code style

- Don't add comments to generated code, and keep comments sparse in hand-written code - only where intent isn't obvious.
- Formatting is enforced: `mise format` runs Spotless (ktlint, 4-space - pinned in root `.editorconfig`) over Kotlin/`*.gradle.kts` and Prettier over the Angular/TS projects. `./gradlew check` runs `spotlessCheck`, so format before committing.

## Testing

- JUnit 5 (Jupiter) platform - `@Test`, lifecycle annotations, Testcontainers JUnit integration.
- Assertions: [Kotest](https://kotest.io/docs/assertions/assertions.html) (`io.kotest:kotest-assertions-core`) only - no AssertJ, JUnit `Assertions`, or `kotlin.test`.
- Name `@Test` methods with backtick-enclosed natural language describing the behavior (e.g. `` `addUser persists the user` ``), not camelCase. Lifecycle/helper methods keep normal identifiers. (Frontend vitest/Playwright tests use natural `it('…')` descriptions.)
- Tests that need real infrastructure beyond Postgres - Playwright e2e (`blcks-e2e`) and qemu/libvirt VM tests - are marked `@Tag("integration")` and are excluded from `test`/`check` by default (opt in with `-PincludeIntegration`; wired in `buildSrc` kotlin-conventions). **Never run integration-tagged tests to verify changes**; verify with the unit/repository/service tests instead.

## Build & environment

Tooling (JDK, Node, …) is managed by [mise](https://mise.jdx.dev/); activate with `eval "$(mise activate zsh)"` before running builds. Start/stop the local stack with `mise env:local:clean-start` / `mise env:local:clean` - prefer these over `docker compose` directly.

A Gradle task that builds a container image is named **`dockerBuild`** (per module) and always depends on `assemble` - never the other way round: `dockerBuild` is **never** hung off `compileKotlin`, `assemble`, `build` or `check`, because the IDE runs those on every build and a `docker build` in that path makes editing crawl. Image builds are always triggered explicitly from mise: a `dev:<module>:build` task runs `dockerBuild` where the module has one, and `assemble` otherwise.
