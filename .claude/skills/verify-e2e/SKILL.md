---
name: verify-e2e
description: Verify changes end-to-end against the real local stack in the blcks project. Use when asked to verify, smoke-test, or validate local changes end-to-end (not just unit tests/builds).
---

# verify-e2e

Exercise the real app rather than a test double. Run the steps **in order**.

## 1. Have the app running

The suite drives a running app - `AppFlows` points Playwright at `http://localhost:4200` and
`http://localhost:8080` - and starts nothing itself. Keycloak (:8081) and Mailpit (:8025) have to
be up too, since the registration journeys go through both.

**Use the `local-dev` skill for this**, and follow it as written: it covers the docker stack, the
two dev servers, what to poll to know each is up, and the seed data. Do not restate its commands
here or improvise around them - in particular, `env:local:clean-start` destroys the local
environment and `local-dev` says to ask before running it.

Nothing about this suite needs a wiped environment: every journey mints its accounts with a
timestamp suffix, so a rerun against an environment that has already been used is fine. Clear the
environment only for a reason of its own, and only after asking.

## 2. Run the e2e tests

```bash
mise run dev:test:e2e
```

The Playwright suite, `@Tag("e2e")`, which `test` and `check` exclude - `TEST_INCLUDE_E2E=1` is
what the task adds. Every Keycloak step is screenshotted to
`blcks-e2e/build/screenshots/<test>/`, which is the first place to look at a failure.

## 3. Report what happened

Faithfully: surface the failing output, and say plainly if a step was skipped or an environment
problem stopped the run. A suite that did not run is not a suite that passed.
