# blcks

Multi-project Gradle build:

- `blcks-backend` — Spring Boot (Kotlin) REST API.
- `blcks-model` — jOOQ-generated data model and repositories (codegen runs the Liquibase changelog against H2).
- `blcks-frontend` — Angular app; its API client is generated from the backend's OpenAPI spec.
- `blcks-keycloak` — Keycloak login theme built with Keycloakify (Angular adapter). `buildKeycloakTheme` packages the theme JAR (Maven-free: a `gradle/mvn-shim/mvn` shim zips it with the JDK `jar` tool); `buildKeycloakImage` builds a Keycloak image with the theme baked in. `assemble` runs both. Verify the theme via `mise keycloak:storybook`.

## Testing

Tests run on the **JUnit 5 (Jupiter) platform** — keep `@Test`, the lifecycle
annotations (`@BeforeEach`, `@BeforeAll`, …) and Testcontainers' JUnit
integration.

**All assertions use [Kotest assertions](https://kotest.io/docs/assertions/assertions.html)
(`io.kotest:kotest-assertions-core`). Do not use AssertJ, JUnit `Assertions`, or
`kotlin.test`.** Use the infix/extension matchers, for example:

## Build

Tooling (JDK, Node, etc.) is managed by [mise](https://mise.jdx.dev/). Activate it
in the current shell before running build commands:

```sh
eval "$(mise activate zsh)"
```

