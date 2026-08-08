---
name: verify-e2e
description: Verify changes end-to-end against the real local stack in the blcks project. Use when asked to verify, smoke-test, or validate local changes end-to-end (not just unit tests/builds).
---

# verify-e2e

Verify changes end-to-end by exercising the real app from a clean state. Always run these steps **in order**:

## 1. Kill all running dev instances

Start from a clean slate so stale processes don't cause port conflicts or misleading results:

```bash
eval "$(mise activate zsh)"
./gradlew --stop                     # stop gradle daemons
pkill -f "bootRun" || true           # backend
pkill -f "ng serve" || true          # frontend dev server
pkill -f "npm start" || true
```

Also stop any leftover app containers from a previous run (`mise env:local:start` begins with `env:local:clean`, which tears down the compose stacks, so this is mostly about stray host processes).

## 2. Start the local environment

```bash
mise env:local:start
```

This cleans, regenerates, builds the Keycloak image, and brings up the base + core docker stacks (`--wait` for health).

## 3. Run the app

`mise dev:local:run` runs the backend (`bootRun`) and frontend (`npm start`) dev servers — both long-running. **Start it in the background** so the session stays free, then wait until the backend and frontend are healthy before proceeding.

```bash
mise dev:local:run   # run in background; wait for backend + frontend to be up
```

If the test or feature needs seed data (the `libvirt` provider + `cx11`/`cx21` server types and the `tenant1` user), run `mise dev:local:seed` once the backend is healthy.

## 4. Run the e2e tests

```bash
mise dev:local:test:e2e
```

Report the outcome faithfully: if e2e fails, surface the failing output; if a step was skipped, say so.
