# Backups while the first rollout runs

Why the backups tab of a postgresql-standalone service says there is nothing yet
while an instance is being deployed, instead of saying that something is wrong.

The words are the ones in the [glossary](GLOSSARY.md): *deployment*, *rollout*,
*apply*, *status*, *stanza*, *pgBackRest repository*.

## What went wrong

The tab reads the repository on the server every time it is opened
(`PgbackrestInfo.read`). The server's address and its pinned host key are both
recorded when the server is created, before the machine exists, so the read
starts being attempted long before there is anything to answer it. A first
rollout therefore went through three states that each put a red alert on a tab
where nothing was wrong:

| State of the rollout | What the read did | What the tab said |
|---|---|---|
| Machine created, sshd not answering yet | ssh failed | "Could not read the backups." |
| Machine up, the postgres role has not installed pgBackRest yet | the command failed | "Could not read the backups." |
| pgBackRest configured, `stanza-create` has not run yet | status code 1 | "The backup repository of this instance cannot be read." |

The last one was a disagreement over pgBackRest's status codes: the controller
and the `postgres_standalone` role both call 0, 1 and 2 readable, while the
console accepted only 0 and 2. Code 1 is a stanza that was never created, which
is what every instance reports before its first backup.

## The rule

Until the first rollout of a deployment is complete, the backups tab says there
is nothing yet. It never says something is wrong.

After the first rollout nothing changed: an instance that cannot be asked says
so, and a repository pgBackRest cannot read says so.

## The gate

`EntityStatusService.wasEver(deployment, DeploymentStatus.idle)` is that point.
`DeploymentHealthCheckJob.skip` stands aside on the same gate for the same
reason: the machine answers before what runs on it is installed, so a reading
taken in that window tells nothing. There is no new state and no extra ssh
session.

It asks whether the deployment ever reached `idle`, not whether it is `idle`
now, so a later apply does not take a tab with backups back to an empty state. A
redeploy is a new deployment and waits for its own first rollout.

## How it reads

`PgbackrestInfo.read` answers with a `PgbackrestReadResult` and throws nothing:

- `Repository` when pgBackRest answered, whatever it said about the repository,
- `NoMachine` when there is no server to ask, or no ssh access reported for it,
- `NotAnswered` when the machine or pgBackRest did not answer.

A returned failure is cached like a successful read
(`CacheConfiguration.POSTGRESQL_BACKUPS`), so a rollout costs one ssh attempt a
minute per deployment rather than one per render of the tab.

`PgbackrestReadResult.toBackupsResponse` puts the gate on the result:

| Result | First rollout complete | Answer |
|---|---|---|
| `Repository`, status code readable | either | the repository |
| `Repository`, any other code | yes | the repository, and the console reports the problem |
| `Repository`, any other code | no | an empty repository |
| `NoMachine` | either | an empty repository |
| `NotAnswered` | yes | the instance could not be asked |
| `NotAnswered` | no | an empty repository |

The read is attempted in every state, so a redeploy that is already past the
pgBackRest tasks shows the repository's backups rather than an empty state: the
stanza is named after the environment and the service and outlives the
deployment.

`PostgresqlBackupsResponse` with no status and no error therefore means one
thing, and the console says it: the instance is still being deployed.

Which pgBackRest status codes are readable is stated in three places, because
three programs act on it: `PgbackrestStatus.readable`, `repositoryOk` in
`postgresql-standalone-backups.ts`, and the assertion in the role's
`pgbackrest.yml`. A change belongs in all three.

## What was considered and dropped

- **Gate on the current deployment status.** `pending` and `working` also happen
  on every later apply, so an instance with backups would fall back to an empty
  state whenever a configuration change is rolled out.
- **Read the role markers of the deployment over ssh** (`RoleMarkers`,
  `RoleMarkerReadResult`). Precise, and only once the session opens. The largest
  part of the window is a machine that has an address and no sshd yet, which
  markers cannot answer, so the gate would be needed as well.
- **Judge by the last provisioner run**
  (`DeploymentService.lastProvisionerRunSuccessful`). It reports the last run
  only, so an instance whose latest apply failed would hide a real repository
  fault behind an empty state.
- **Match the ssh and pgBackRest error text** for "not installed yet". Fragile,
  and it would put the server's words into a decision the console reads.

## Risks

- A deployment that reached `idle` before this change keeps its recorded status,
  so the gate is open for existing instances without a rollout.
- The tab lags the rollout by up to a minute, the life of the cache entry. It
  does that for the positive answer as well.
