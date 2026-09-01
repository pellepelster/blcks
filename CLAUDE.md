# Instructions for Agents

Read this file first. It contains rules for the complete repository.

## Prime Directives

* Use ASD-STE100 Simplified Technical English for all new or changed documentation (repository and public
  documentation!) Find the canonical vocabulary in docs/GLOSSARY.md.
* The nearest applicable AGENTS.md controls path-specific guidance. Root rules still apply when nested guidance is more
  specific.
* Add code documentation for public APIs and important fields, functions, types, invariants, and lifecycle behavior.
  Future maintainers must not have to infer this information from call sites.
* Keep tests and documentation up to date when changing behavior.
* Run verification that can find regressions in the changed area.
* Never claim full verification when only a partial signal was run.
* Never log PII: no raw login names, display names, email addresses, submitted auth identifiers, OAuth/OIDC provider
  subjects, tokens, passwords, auth codes, reset links, raw IPs, or full query strings.

## Architecture

What the names in [ARCHITECTURE.md](ARCHITECTURE.md#naming) stand for: which class may talk to which.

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
- Paths on a machine follow the [storage layout](doc/STORAGE.md): derived in `ModelConstants`, passed to a role, never
  assembled at a call site.
- Required `<Type>Request` attributes are non-nullable; only genuinely optional inputs are nullable.
- **The frontend references an entity by id, never name**: a `UUID` in the request, the `id` on the `<Type>Response`.
  Name lookups stay where a human types one - the admin API and `blcks-admin-cli`.

### Frontend patterns

- Reusable UI shells live in `blcks-frontend/src/app/shared`, imported via its index; each gets a dev-only story page
  under `/stories/*` (`app.routes.ts`) and a Playwright spec in `e2e/`.
- Entity pages open with `app-entity-overview-panel` - name, status/health as colored text (`statusColor`/`healthColor`
  pipes), then created/updated. List pages use `app-resource-list-page` with the same pipes. Empty values render as `-`
  throughout.
- **Every request a page makes goes through `load`/`loaded`/`poll` from `shared/load.ts`**, never a bare
  `subscribe({ next })`, and the template renders all three states - loading, error, value. A failed call shows an alert
  that names what failed; details in [doc/FRONTEND.md](doc/FRONTEND.md).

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

## Build & Environment

* Tooling (JDK, Node, …) comes from [mise](https://mise.jdx.dev/); run `eval "$(mise activate zsh)"` before building.
  Start/stop the local stack with `mise env:local:clean-start` / `mise env:local:clean`, not `docker compose`.
* Deployed environments are `mise env:dev:create` / `mise env:prod:create` - terraform, then the ansible playbook.
  Prerequisites and follow-up: [environments/README.md](environments/README.md).
* Generative tasks like code generation or docker image builds must not be part of the `compileKotlin`, `assemble`,
  `build` or `check` chain to avoid slow build. Those tasks are always explicitly from `mise`.

## Simplified Technical English

Use ASD-STE100 Simplified Technical English, Issue 9 (January 2025), including its controlled dictionary, for all new or
changed documentation in this repository. This scope includes the docs website.

Use canonical product, API, user-interface, and configuration terms as technical terms. For blcks terms, use the
canonical vocabulary in [doc/GLOSSARY.md](doc/GLOSSARY.md). Do not change code, commands, literal names, or quotations.
