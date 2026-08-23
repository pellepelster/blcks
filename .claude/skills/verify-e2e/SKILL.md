---
name: verify-e2e
description: Verify changes end-to-end against the real local stack in the blcks project. Use when asked to verify, smoke-test, or validate local changes end-to-end (not just unit tests/builds).
---

# verify-e2e

Exercise the real app from a clean state. Run the steps **in order**.

## 1. Kill running dev instances

Stale processes cause port conflicts and misleading results:

```bash
eval "$(mise activate zsh)"
./gradlew --stop
pkill -f "bootRun" || true      # backend
pkill -f "ng serve" || true     # frontend
pkill -f "npm start" || true
```

Containers need no separate step - `mise env:local:clean-start` begins with `env:local:clean`,
which tears down the compose stacks.

## 2. Start the local environment

```bash
mise env:local:clean-start
```

Cleans, regenerates, builds the Keycloak image and brings up the base + core stacks (`--wait`).

## 3. Run the app

`mise dev:run` starts the backend (`bootRun`) and frontend (`npm start`) dev servers - both
long-running, so **start it in the background** and wait until both are healthy.

If the change needs seed data, run `mise dev:seed` once the backend is up. It registers the
`tenant1` user, the `hetzner-cloud-shared` and `libvirt-local` providers, and the `CX23`/`CX33`
(hetzner) and `small`/`large` (libvirt) server types. It reads a hcloud token from `pass`, so it
fails without that entry.

## 4. Run the e2e tests

```bash
mise dev:test:e2e
```

Report the outcome faithfully: surface failing output, and say so if a step was skipped.
