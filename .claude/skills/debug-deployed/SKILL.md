---
name: debug-deployed
description: Inspect a deployed blcks environment (dev = blcks-test.de, prod) over SSH - container status, controller and caddy logs, the live caddy config, the log store. Use when a deployed host misbehaves: the maintenance page instead of the console, a 5xx from api/console/s3, a container that will not stay up, or a job that logged nothing.
---

# debug-deployed

Read-only diagnosis of a **deployed** environment. For the local stack use `local-dev` instead.

Two hosts per environment, each with its own SSH task:

| Host | dev task | prod task | Runs |
| --- | --- | --- | --- |
| controller | `env:dev:controller:ssh` | `env:prod:controller:ssh` | caddy, controller, keycloak; vector and postgres run on the host, not in a container |
| logs | `env:dev:logs:ssh` | `env:prod:logs:ssh` | VictoriaLogs behind vmauth |

`dev` serves `blcks-test.de`. Needs mise on the path:

```bash
eval "$(mise activate zsh)"
```

## Run one command instead of an interactive shell

The tasks open an interactive session, which a non-interactive agent cannot drive. Both are a
one-line `ssh -F <config> <host>`, so **append the command to the same invocation**:

```bash
ssh -F output/environments/dev/ssh/config blcks-dev-controller '<command>'
ssh -F output/environments/dev/ssh/config blcks-dev-logs '<command>'
```

Use `-o ConnectTimeout=15` so an unreachable host fails fast rather than hanging the tool call.

The SSH config and key under `output/environments/<env>/ssh/` are written by terraform. Missing or
stale (host key mismatch after a rebuild): re-run `mise run env:dev:tf:instance:apply`, which rewrites
them. Never edit them by hand.

## Do not change a deployed host from the shell

Diagnose over SSH, then fix in the repo and redeploy with `mise run env:dev:ansible:run`. A
`podman`, `systemctl` or config edit typed on the host is erased by the next playbook run and hides
the real cause from everyone after you. Restarting a container to confirm a hypothesis is the one
reasonable exception - say so when you report it.

## Where to look

Containers are rootful podman under systemd quadlets, so `podman` needs no `sudo` as this user:

```bash
podman ps -a --format "{{.Names}}\t{{.Status}}\t{{.Image}}"   # who is up, and since when
systemctl --no-pager --failed                                  # units that gave up
podman logs --tail 200 controller                              # spring boot startup and jobs (ECS json)
journalctl -u controller.service --no-pager -n 100             # why a unit will not start at all
journalctl -u vector.service --no-pager -n 50                  # the log shipper, a native unit
```

The controller writes ECS json. Make it readable with `jq`; a line that is not json (the jvm before
logging starts) is printed as it is:

```bash
podman logs --tail 200 controller 2>&1 | jq -rR '(fromjson? | "\(.["@timestamp"]) \(.log.level) \(.message)\(.error.stack_trace // "" | if . == "" then "" else "\n" + . end)") // .'
```

`Up 3 minutes` on a host provisioned hours ago means it is restart-looping - read the logs from the
previous run with `podman logs --previous`.

## The maintenance page, and other 5xx from the platform hosts

`api`, `s3` and `console` are all one reverse proxy to the controller; `idp` goes to keycloak. Caddy
turns a 502/503/504 from any upstream into the maintenance page (`handle_errors` in
`CaddyProxyManager`), so **the maintenance page means the upstream is unreachable, not that caddy is
broken**. Probe from outside first - which hosts fail tells you which upstream is down:

```bash
for h in api idp s3 console; do printf "%-8s " "$h"; \
  curl -s -o /dev/null -w "%{http_code}\n" "https://$h.blcks-test.de/"; done
```

A `403` on `idp` under `/admin` or `/realms/master` is not a fault: caddy refuses keycloak's
admin console, admin api and master realm on the public host. Reach them with
`mise env:dev:keycloak:tunnel` and `http://localhost:18081/admin/`.

All of `api`/`s3`/`console` failing while `idp` answers points at the controller, or at the address
caddy dials it on. The config caddy actually runs is the authority - the controller pushes it
through the admin API, so it need not match the Caddyfile or the source:

```bash
podman exec caddy wget -qO- http://localhost:2019/config/apps/http/servers/blcks/routes
```

Check each route's `upstreams[].dial`. Everything on the shared `blcks` network addresses its peers
by **container name** (`controller:8080`, `keycloak:8080`); a `dial` of `localhost:8080` inside the
caddy container points at caddy itself and always fails. `dial` comes from
`solidblocks.addresses.local-address`, so a wrong value there is a config-binding bug in the repo,
not a caddy fault. Confirm reachability separately:

```bash
podman exec caddy wget -qO- --timeout=5 http://controller:8080/actuator/health
```

A 404 there still proves the dial works - only a connection error does not.

## Controller configuration that silently did not apply

`site.yml` passes plain environment variables, and Spring binds them by relaxed binding, so a
variable whose name does not match a property is **ignored without any log line** and the code
default is used instead. The first segment has to be the full property prefix: `solidblocks.addresses`
binds `SOLIDBLOCKS_ADDRESSES_*`, not `SOLIDBLOCKS_*`. When a deployed value looks like the default,
compare the variable in `site.yml` against the `@ConfigurationProperties(prefix = ...)` class and the
`${...}` placeholders in `application.yml`. There is no `application-dev.yml`: on a deployed
environment every value comes from `application.yml` or a variable.

## Logs across the whole environment

Caddy access logs, the controller's journal and the service shippers land in VictoriaLogs on the
logs host. Tunnel the UI and open `http://localhost:9429` (a long-running foreground command -
background it):

```bash
mise run env:dev:logs:ui
```

The controller's log is in the root tenant (`0:0`), in its own stream:

```text
_stream:{scope="platform",component="controller"} level:ERROR
```

## Postgres

Runs on the controller host itself, not in a container, as a per-cluster unit
(`postgresql@18-blcks_dev.service` on dev - `systemctl list-units 'postgres*'` gives the name, and
the bare `postgresql.service` is only the wrapper, so its `exited` state is normal):

```bash
systemctl status --no-pager postgresql@18-blcks_dev.service
```

Its data directory comes from
`postgres_standalone_base_data_dir` in `site.yml`; changing that path points the cluster at an empty
directory, which reads downstream as a controller that started cleanly against an empty database -
liquibase logging `initial-blcks-schema` on an environment that already had data is that symptom.

## Report what you found

Name the failing component and the evidence you read. Do not present a healthy `podman ps` as a
healthy environment - a container that is up can still be unreachable.
