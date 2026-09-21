# blcks-cli

`blcks-cli`, the blcks CLI. It reads what an account has, and it opens a local port that reaches a
service on the machine of its deployment, through a WireGuard tunnel that the CLI runs in
its own process.

There is no network interface, no route and no root. The tunnel is wired to a userspace
network stack, and the CLI dials that stack instead of the operating system. Two
properties follow. Every server can use the same tunnel subnet, because each tunnel is
its own stack. And no other program on the machine can reach the far side.

## Use

```
blcks-cli auth login
blcks-cli environments list
blcks-cli connect postgres-1
```

Each command has a `--help` that says what it does, which flags it takes, what it changes,
and shows examples. `blcks-cli auth whoami` says whether this machine has a session, and for
which installation. All commands except `auth login` and `version` need a session.

The first connection to a service also installs this machine as a peer on the server,
which takes a moment. Later connections do not.

While `connect` waits - for that install, which is an ansible run on the server, and for the
tunnel to come up - it says what it is waiting for and how long it has been waiting. That
line is rewritten in place on a terminal, and said once anywhere else, as the upload bar is.

The device key is made on first use and kept in `~/.config/blcks/device.key`. Only its
public half goes to the controller. Do not copy this directory to a second machine: two
peers with one key confuse the endpoint that the server records for the peer, and then
neither connection works. Run `blcks-cli connect` on the second machine instead, which makes
a device of its own.

## Read what you have

Four things have a `list` command and a `get` command: `environments`, `services`,
`deployments` and `domains`.

```
blcks-cli environments list
blcks-cli services list --type pages
blcks-cli deployments list --active
blcks-cli domains list
```

`get` reads one thing. Give it a `--name` or a `--resource-id`, but not both:

```
blcks-cli services get --name website
blcks-cli domains get --resource-id ph7k2m4x9q1c
```

A deployment has no name, because it is one rollout of one service into one environment.
Thus `deployments get` takes its resource id, or the service and the environment that hold
it. Without `--version` you get the rollout that the service runs now:

```
blcks-cli deployments get --service-name website --environment default
blcks-cli deployments get --service-name website --environment default --version 3
blcks-cli deployments get --resource-id d4n8r2w6y1jf
```

The CLI finds a name or a resource id in the list that it reads, because the API speaks
only in ids. If it does not find the name, it tells you the names that are there.

A command that names one thing calls its flags `--name` and `--resource-id`. A command that
names more than one says which is which, so nothing has to be guessed: `--service-name`,
`--service-resource-id`, `--environment` and `--env-resource-id`. The plain `--resource-id` of
`deployments get` is the deployment's own, which is the thing that command reads.

`deployments list` keeps only what you ask for by the same four flags:

```
blcks-cli deployments list --active --service-name website
blcks-cli deployments list --env-resource-id d4n8r2w6y1jf
```

### Format

`--format` tells a command how to write its answer. It is `text` if you do not set it,
which writes columns for a `list` and one line for each field for a `get`. Set it to
`json` to get the answer of the API: an array for a `list`, an object for a `get`.

```
blcks-cli services list --format json | jq -r '.[] | select(.health != "healthy") | .name'
```

The answer goes to stdout. All other text, such as a note, a warning or an error, goes to
stderr. Thus you can send the answer to a different program, and you continue to see the
messages. An empty list writes nothing to stdout in the `text` format, and `[]` in the
`json` format.

`auth whoami` and `version` also answer in `json`. Their objects are the CLI's own, because
the API does not know which installation or which binary you use:

```
blcks-cli auth whoami --format json   # {"environment": "prod", "api": "...", "user": "...", "tenant": "...", "config": "..."}
blcks-cli version --format json       # {"version": "..."}
```

`auth login`, `auth logout` and `connect` answer nothing on stdout. The exit code says
whether they did what you asked.

### Exit codes and errors

The exit code says what kind of thing went wrong. The message on stderr says which.

| Exit code | Meaning                                                                          |
| --------- | -------------------------------------------------------------------------------- |
| `0`       | The command did what you asked, or you ended a `connect` with ctrl-c.            |
| `1`       | The command failed: the backend refused, the network, a file.                     |
| `2`       | The command line was wrong: an unknown command, flag or argument, a flag without its pair, or a bad `--format` or `$BLCKS_ENV`. |
| `3`       | This machine is not logged in, or the session expired. Run `blcks-cli auth login`.   |
| `4`       | The account has nothing with that name: no such service, environment, domain, deployment or server type. |

In the `text` format, an error is one line on stderr that starts with `error:`. In the
`json` format, an error is one object on stderr, so a program does not have to parse a
sentence. The object repeats the exit code:

```
$ blcks-cli services get --name blog --format json
{
  "error": "no service with name \"blog\", available: site, app",
  "exit": 4
}
```

## Roll out a new build

Two commands do what a build server does after it makes an archive: send it, and roll it
out.

```
blcks-cli java-spring upload-artifact build/libs/app.jar --name app
blcks-cli services deploy --service-name app --environment default
```

`java-spring upload-artifact` sends the jar or the distribution that a java-spring service
runs, and selects it as the archive the service runs. Name the service with `--name` or
with `--resource-id`, as a `get` does. The command answers the stored artifact, and says on
stderr which generation it became. Every generation is kept, so an earlier one can be
selected again in the console.

The archive is streamed rather than read into memory, so an upload of any size costs the
same, and a progress bar shows how far it has got. The bar is drawn on stderr and only when
stderr is a terminal, so a pipeline or a build log reads as it always did. `--no-progress`
turns it off on a terminal as well.

`services deploy` rolls the service out into one environment, with the configuration it
holds now, and answers the deployment it made:

```
blcks-cli services deploy --service-name app --environment default
blcks-cli services deploy --service-resource-id ph7k2m4x9q1c --env-resource-id d4n8r2w6y1jf
```

The first rollout of a service into an environment makes the machine it runs on, and
`--server-type` says what kind to make. A later rollout goes onto the machine that is there
already, and needs no server type:

```
blcks-cli server-types list
blcks-cli services deploy --service-name app --environment default --server-type CX23
```

`server-types list` prints what this account may deploy onto: the name, its provider, and
what the machine holds. The name is what `--server-type` takes.

The command returns as soon as the rollout is asked for. The machine is made and the roles
are applied after that, so `deployments get` is what says whether it is running:

```
blcks-cli deployments get --service-name app --environment default
```

A rollout pins what it runs, so a deployment already on a machine keeps its archive until
the next `services deploy`.

## Which port

A service says which ports it exports. If it exports one, `connect` uses it. If it
exports more, give `--port` the name of the one you want. `--port` also accepts the port
number.

## For developers of the CLI

Everything below is about building this CLI, not about using it.

### Which installation

The CLI reaches one of three installations. It is a closed set: a tunnel is opened with
what the far side says, so where the far side is has to be chosen and not typed.

It is a variable rather than a flag on purpose. `connect --environment` already means the
environment a service runs in, and one word for two things is how somebody ends up
tunnelling into the wrong installation.

| `$BLCKS_ENV`                   | API                       | Login                  |
| ------------------------------ | ------------------------- | ---------------------- |
| nothing, or `prod`             | `https://api.blcks.de`    | `https://idp.blcks.de` |
| `test`                         | `https://api.blcks-test.de` | `https://idp.blcks-test.de` |
| `local`                        | `http://localhost:8080`   | `http://localhost:8081` |

Sessions are kept per installation, so logging in to more than one is not logging out of
the others.

`mise run dev:cli:run -- <arguments>` sets `BLCKS_ENV=local` for you.

### Build

The API client in `internal/api` is generated from the backend's OpenAPI spec and is not
in git, so generate it before the first build:

```
mise run dev:generate
mise run dev:cli:build:host
mise run dev:cli:test
```

`mise run dev:cli:build:host` makes `build/blcks-cli` for this host.
`mise run dev:cli:build` makes a binary for each released platform, from this host:
`build/blcks-cli-<os>-<architecture>` for linux, macOS and windows, the windows ones with
a `.exe` extension.

`mise run dev:cli:run -- connect --help` runs the CLI against the local stack.

### Layout

| Package           | Holds                                                          |
| ----------------- | -------------------------------------------------------------- |
| `internal/api`    | the generated API client; never edit, it is rewritten           |
| `internal/client` | what the spec does not say: which host, the bearer token, and the streamed upload |
| `internal/auth`   | the OAuth 2.0 device authorization flow that `auth login` uses       |
| `internal/config` | the device key and the tokens, in `~/.config/blcks`             |
| `internal/tunnel` | the userspace WireGuard peer and its network stack              |
| `internal/forward`| the local listener, and the copying between the two sides       |
| `internal/ports`  | which exported port a connection forwards to                    |
| `internal/output` | how a command writes its answer: the columns, and the json      |
| `internal/progress`| the upload's bar and the waiting line, on a terminal and nowhere else |
| `internal/cli`    | the commands                                                    |
