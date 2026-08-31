---
name: local-dev
description: Run the blcks backend and frontend dev servers locally, with hot reload. Use when asked to start, run, restart or stop the app locally, to bring up the dev servers, or to look at a change in the running app rather than only in tests.
---

# local-dev

Two long-running dev servers, started separately so each can be restarted or read on its own.
Both **must** be started in the background - they never exit - and both need mise on the path:

```bash
eval "$(mise activate zsh)"
```

## 1. The local stack has to be up first

Both servers talk to Postgres, Keycloak and the log store, which run in docker. Check before
starting anything:

```bash
ss -ltn | grep -qE ':8081|:8888' && echo "stack up" || echo "stack down"
```

Up: go to step 2, and leave the stack alone. It is meant to outlive a dev server restart.

Down or wedged, the way back is:

```bash
mise run env:local:clean-start
```

> [!WARNING]
> **Ask first, every time.** This is not a start command. It runs `env:local:clean` before it
> starts anything, which takes both docker stacks down `--volumes` - the application database,
> the Keycloak realm and the log store all go with them. Every tenant, service, deployment and
> machine record in the local environment is destroyed, and the reader has to seed and click
> them back. There is no undo and no dump unless someone ran `mise run dev:data:dump` first.
>
> Ask, name what will be lost, and wait for an answer. "The stack looks down" is not consent,
> and neither is a request to start the app. If the answer does not come, say the stack is down
> and stop there rather than clearing it to get going.

It also regenerates code, rebuilds the Keycloak image and re-runs both terraform stacks, so it
takes minutes. When only the data is wanted back and the stack is otherwise healthy,
`mise run dev:data:restore` reloads the last dump without destroying anything.

## 2. Backend

```bash
mise run dev:backend:run
```

Starts `bootRun` **and** a `./gradlew -t :blcks-controller:classes` watcher beside it. Devtools
restarts the app whenever the watcher recompiles, so a Kotlin edit needs no restart from you -
wait for the app to come back instead of starting a second one.

It serves on **:8080**, and answers health on its own management port, which is what to poll:

```bash
until curl -sf --max-time 2 http://localhost:8090/actuator/health >/dev/null; do sleep 2; done
```

A cold start is a Gradle build first, so allow a few minutes before treating it as stuck. When it
does look stuck, read the log rather than guessing - the two most common causes are port 8080
still held by an older run, and the stack from step 1 not being up.

## 3. Frontend

```bash
mise run dev:frontend:run
```

`ng serve` on **:4200**, proxying the API to the backend. It hot-reloads on save, so an edit to a
template, a component or the stylesheet is visible without a restart.

```bash
until curl -sf --max-time 2 http://localhost:4200/ >/dev/null; do sleep 2; done
```

It compiles the whole app on first start, so a first request may hang for a moment after the port
opens. If it exits complaining about missing packages, run `mise run dev:frontend:install`.

## 4. Signing in

An empty database has no tenant, so the console has nothing to sign in with. `mise run dev:seed`
registers `tenant1` / `password1` along with the providers and server types. It reads a hcloud
token from `pass` and fails without that entry.

The story pages under `/stories/*` need no sign-in, which makes them the cheapest way to look at
a shared component.

## Ports

| what | port |
| --- | --- |
| frontend | 4200 |
| backend | 8080 |
| backend health | 8090 |
| keycloak | 8081 |
| caddy | 8888 |

## Stopping

```bash
pkill -f "bootRun"; pkill -f "ng serve"; ./gradlew --stop
```

`./gradlew --stop` matters for the backend: the `-t` watcher is a Gradle daemon and outlives a
killed `bootRun`, and the next start then fights it for the build directory.

Stopping the dev servers leaves the docker stack up, which is what should happen: the data lives
there, and the next start wants it. Nothing in this skill tears it down - `env:local:clean-start`
is the only thing that does, and it is not to be run without asking (step 1).
