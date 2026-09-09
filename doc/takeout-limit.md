# Takeout request limit

A **deployment** takes at most one **takeout** every fifteen minutes. The limit
is **configuration**, so an operator can raise it, lower it, or set it out of the
way. A request that comes too soon is refused with the wait, and nothing is
created.

The counting is the `RateLimiter` the sign-up endpoints already use, so this is
a second user of that framework rather than a second framework. Which engine
counts the buckets is not this limit's business; see
[a rate limiter that can move to the database](rate-limiting-backend.md).

The words are the ones in the [glossary](GLOSSARY.md): *takeout*, *deployment*,
*service*, *environment*, *tenant*.

## Why

A takeout is the most expensive thing a tenant can ask for. It runs a command on
the machine of the deployment, a database dump for a PostgreSQL standalone, it
streams the result into an archive, and it keeps that archive in the tenant's
bucket for the retention window. The only thing that stopped a second one was
the pending index: one takeout per deployment at a time. As soon as one
finished, the next could start.

So a tenant who held the button, or a script that retried on every failure,
could keep one machine dumping without a pause and fill the bucket with archives
that nobody downloaded. Nothing in the code said no.

The limit is a brake, not a quota. It says how often a deployment may be
exported, not how much a tenant may export in total. A tenant who wants a
takeout every fifteen minutes gets one.

## The configuration

One `RateLimit` on `SolidblocksTakeoutConfiguration`, the pair the sign-up
limits are already written as: how many attempts a key holds, and the window the
bucket refills over.

| Property | Default |
|---|---|
| `solidblocks.takeout.request-limit.capacity` | `1` |
| `solidblocks.takeout.request-limit.window` | `15m` |

One attempt per fifteen minutes, and no burst: with a capacity of one there is
no allowance to save up by staying quiet.

Nothing is written in `application.yml`. The defaults in the Kotlin class are
the whole configuration, which is how `RegistrationProperties` is already
arranged, and an environment that wants other numbers overrides
`solidblocks.takeout.request-limit.*` in its own profile. No deployed
environment needs a variable to run the default, so there is none.

An operator who wants the limit out of the way raises the capacity rather than
setting a zero, which `RateLimit` refuses. That is the idiom
`application-local.yml` already used for the five sign-up limits.

### Where the limit does not bite

| Where | How |
|---|---|
| Local stack, e2e suite | `application-local.yml` sets a capacity of `1000` |
| Controller tests | `application-test.yml` sets a capacity of `1000` |
| Deployed | sets nothing and gets the default above |

The test profile is not optional. `TakeoutServiceTest` exports one deployment
twice inside a single test, because it is about the pending slot rather than the
brake, and a capacity of one refuses the second. A test of the brake itself
pins its own number with `@TestPropertySource`, which wins over the profile.

## Per deployment

The key is the deployment's id. That is the granularity the rest of the takeout
code has: a takeout is of a deployment, the pending slot is per deployment, and
the console's export button is withdrawn per deployment. A service that runs in
two environments is two deployments, so each can be exported on its own
schedule. The data of one environment is not the data of the other, and a tenant
exporting production must not be blocked by an export of staging.

The id goes into the bucket as it is, without the digest `RateLimitKeys` puts on
the sign-up keys. That class exists to keep PII out of the buckets; a deployment
id names a row rather than a person, and it is in the log lines of this package
already.

There is no per-tenant and no installation-wide takeout limit.

## What the bucket spends, and when

A token is spent when a takeout is requested, at the moment `TakeoutService`
decides to create one. Three consequences follow from the mechanism rather than
from a rule anybody has to remember:

* **The clock runs from the request, not from the result.** An export can run
  for the better part of an hour; `commandTimeoutMinutes` alone is 45. A limit
  measured from the end would stack the wait on top of that run, so a deployment
  with a slow export would get far fewer than one takeout per window.
* **A failed export costs the same as one that finished.** The command ran on
  the machine and the time was spent, and a script retrying a failing export is
  exactly the load this is a brake on. A token bucket cannot give a token back,
  so this is not a setting.
* **A request handed the takeout already in flight costs nothing.** The check
  sits after that short-circuit, so a caller who asks again while an export runs
  gets that export's row and never a refusal.

Two more, smaller:

* A request that spends a token and then loses the pending-index race spends it
  for nothing. The caller is handed the winner's takeout, which is the outcome
  it wanted, and the next window it waits is its own.
* A refusal costs nothing. The bucket is left alone when it refuses, so a caller
  who keeps asking does not push its own wait further out.

## What in-memory costs

The buckets live in one process and are lost on a restart, like every other
cache of this application. Two things follow, and both were already true of the
sign-up limits:

* **A restart forgives the wait.** A controller that restarts inside the window
  lets the next takeout through. The limit is a brake on bulk, not an audited
  quota.
* **A second controller node would give each its own bucket**, so the effective
  limit would be one takeout per window per node. The controller runs as one
  node today, and [multi-node scheduling](controller-scheduler-multi-node.md) is
  a proposal rather than a decision.

Neither is worth a table to avoid. The wait exists so that a loop cannot run a
machine flat, and a loop does not restart the controller.

## Where the limit is checked

`TakeoutRateLimiter`, beside the takeout code in `backend/takeout`, the way
`RegistrationRateLimiter` sits beside the sign-up code it limits. It holds the
one `RateLimiter`, turns a refusal into the exception with the message, and is
the only thing that knows a takeout is limited at all.

`TakeoutService.request(deployment, permissions)` calls it. That is the one
place a takeout is created; the service-and-environment overload resolves its
deployment and calls this one, and no job or sweep creates takeouts.

The order inside the method, with the check second to last:

1. the deployment is known, active, and not being undeployed
2. its service type supports a takeout
3. a pending takeout is handed back
4. **a token is spent, or the request is refused**
5. `repository.create`

Step 4 sits after step 3 so a poll never spends a token, and after steps 1 and 2
so a request that is wrong for another reason is told that reason instead of
being told to wait for a takeout it could never have had.

`tryConsume` is atomic per key, so two requests that arrive together spend two
tokens and never the same one. With a capacity of one the second is refused, and
the pending index remains the backstop it was.

## The refusal

`429 Too Many Requests`, with `Retry-After` in seconds and a body carrying
`ErrorCodes.RATE_LIMITED`, which is what `RateLimitedException` and
`ApiExceptionHandler.handleRateLimited` already produced. The message names the
wait, rounded up so a caller that waits exactly that long is not refused again
for the seconds that were dropped:

```
a takeout of this deployment was requested recently, the next one can be requested in 15 minutes
```

The console needed no change. `DeploymentExports.create` already routes a failed
request through `toErrorMessages`, which renders the backend's own message, and
`FormErrors` shows an error with no field as an alert above the table.

A refused request writes no activity log entry. Nothing happened to the
deployment, and the log records what did.

## Tests

* `TakeoutRateLimiterTest`: a plain unit test with no Spring, built the way
  `RegistrationRateLimiterTest` is. One deployment may be exported only so
  often, another is not held back by it, the refusal names the wait, a refusal
  spends nothing, and a raised capacity is what puts the brake out of the way.
* `TakeoutRequestLimitTest`: where the brake meets the service, with the
  production capacity pinned back through `@TestPropertySource`. A deployment
  whose export ended is not exported again straight away, a request handed the
  export already in flight is never refused, and a deployment in another
  environment is exported while the first one waits. It ends the first export
  through the repository rather than by running it, which is what separates the
  two things that stop a second takeout: the slot is the index, the wait is the
  bucket.
* `ConfigurationBindingTest`: the limit binds under its own name, and the
  default is one export every fifteen minutes. A mistyped key would bind nothing
  and leave a deployed installation on a default that looks deliberate.

## Not part of this change

* A per-tenant or installation-wide takeout limit. Either is one more
  `RateLimiter` with a different key.
* A limit that survives a restart or holds across nodes.
* A limit on how many archives a tenant may keep, or on their total size.
  Retention already expires them.
* Withdrawing the console's export button while the wait runs. The console would
  need the window on the wire to know when the button comes back, and a response
  field is a wider change than the refusal it saves. The reader gets the message
  and the wait.
* A limit on the admin API of its own. An operator asking for a takeout is not
  the load this is about, but the check sits in the service, so it applies to
  every caller.

## Open questions

* Whether fifteen minutes is right. Nothing in the code or in an existing
  environment argues for another number, and the setting exists so the operator
  can pick.
* Whether a restart forgiving the wait is acceptable. It is what the sign-up
  limits do, and a takeout costs a machine's time rather than a Keycloak user
  and an email, so the answer is not obviously the same one. If it is not, the
  limit needs a durable store.
