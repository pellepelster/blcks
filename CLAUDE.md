# blcks

Multi-project Gradle build:

- `solidblocks-backend` — Spring Boot (Kotlin) REST API.
- `solidblocks-model` — jOOQ data model/repositories; codegen runs the Liquibase changelog against H2.
- `solidblocks-frontend` — Angular app; API client generated from the backend's OpenAPI spec.
- `solidblocks-keycloak` — Keycloakify (Angular) login theme. `buildKeycloakImage` bakes it into a Keycloak image; `assemble` builds both. Preview via `mise keycloak:storybook`.

## Naming

- **Source code** uses `solidblocks`: module names/dirs `solidblocks-*`, JVM package / Gradle group `de.solidblocks`.
- **Generated artifacts and runtime/infra identifiers use `blcks`** — Keycloak realm, client ids (`blcks-frontend`), theme name/image (`blcks-keycloak`), database/datasource, compose project/network (`blcks-local`), email domain (`blcks.local`), theme assets. npm/Angular `name` fields stay `blcks-*`. Keep new artifacts on this split.

## Code style

- Don't add comments to generated code, and keep comments sparse in hand-written code — only where intent isn't obvious.
- Formatting is enforced: `mise format` runs Spotless (ktlint, 4-space — pinned in root `.editorconfig`) over Kotlin/`*.gradle.kts` and Prettier over the Angular/TS projects. `./gradlew check` runs `spotlessCheck`, so format before committing.

## Testing

- JUnit 5 (Jupiter) platform — `@Test`, lifecycle annotations, Testcontainers JUnit integration.
- Assertions: [Kotest](https://kotest.io/docs/assertions/assertions.html) (`io.kotest:kotest-assertions-core`) only — no AssertJ, JUnit `Assertions`, or `kotlin.test`.
- Name `@Test` methods with backtick-enclosed natural language describing the behavior (e.g. `` `addUser persists the user` ``), not camelCase. Lifecycle/helper methods keep normal identifiers. (Frontend vitest/Playwright tests use natural `it('…')` descriptions.)

## Build & environment

Tooling (JDK, Node, …) is managed by [mise](https://mise.jdx.dev/); activate with `eval "$(mise activate zsh)"` before running builds. Start/stop the local stack with `mise env:local:start` / `mise env:local:clean` — prefer these over `docker compose` directly.
