# solidblocks-frontend

Angular app for blcks. The API client under `src/app/api` is generated from the
backend's OpenAPI spec; authentication runs against Keycloak via `keycloak-js`,
and styling is Bootstrap 5.3 color modes (a "paper" light and a "terminal" dark
theme).

Tooling (JDK, Node, …) is managed by [mise](https://mise.jdx.dev/); the Gradle
`solidblocks-frontend` project wraps these npm scripts for CI.

## Development server

```bash
npm start
```

Serves on `http://localhost:4200`. Requests to `/api` are proxied to the backend
at `http://localhost:8080` (see `proxy.conf.json`); start the local stack with
`mise env:local:start` so the backend and Keycloak are reachable.

## Build

```bash
npm run build
```

Outputs to `dist/`. The production configuration swaps `environment.ts` for the
target environment via `fileReplacements`.

## Tests

```bash
npm test          # unit tests (Vitest)
npm run e2e       # component-story / e2e tests (Playwright, needs a dev server)
```

`npm run e2e` reuses a running `npm start` or starts one itself. The Playwright
specs drive the dev-only story routes under `/stories/*`, which are excluded from
production builds.

## Formatting

```bash
npm run format        # write
npm run format:check  # verify
```

Prettier is also wired into the repo-wide `mise format` / `./gradlew check`.

## Layout

- `src/app/api` — generated OpenAPI client (do not edit by hand).
- `src/app/dynamic-form` — the backend-driven form kit (field controls, the
  config renderers and the `wizard-form` form-model helpers).
- `src/app/services` — the service list, creation wizard and editor.
- `src/app/shared` — cross-cutting UI shells and helpers (the resource list page,
  the entity overview panel, status/health pipes); import via its index.
- `src/app/auth` — Keycloak wrapper, route guards and the bearer interceptor.
