# Takeout request limit

A plan. A **deployment** takes at most one **takeout** every fifteen minutes.
The interval is **configuration**, so an operator can raise it, lower it, or
switch it off. A request that comes too soon is refused with the wait, and
nothing is created.

The words are the ones in the [glossary](GLOSSARY.md): *takeout*, *deployment*,
*service*, *environment*, *tenant*.

## Why

A takeout is the most expensive thing a tenant can ask for. It runs a command
on the machine of the deployment, a database dump for a PostgreSQL standalone,
it streams the result into an archive, and it keeps that archive in the tenant's
bucket for the retention window. The only thing that stops a second one today is
the pending index: one takeout per deployment at a time. As soon as one
finishes, the next can start.

So a tenant who holds the button, or a script that retries on every failure, can
keep one machine dumping without a pause and fill the bucket with archives that
nobody downloads. Nothing in the code says no.

The limit is a brake, not a quota. It says how often a deployment may be
exported, not how much a tenant may export in total. A tenant who wants a
takeout every fifteen minutes gets one.

## What the limit is

One setting: the shortest time between two takeout requests of the same
deployment.

| Property | Default | Environment variable |
|---|---|---|
| `solidblocks.takeout.minimum-request-interval` | `15m` | `BLCKS_TAKEOUT_MINIMUM_REQUEST_INTERVAL` |

`0` switches the limit off. Unlike a count of environments or servers, an
interval of zero is a sensible setting rather than a misconfiguration: it is
what the local stack and the test profile run with. A negative value is refused
at startup.

The name is `minimum-request-interval` and not `interval`, because
`solidblocks.takeout.interval` is taken. That one is how often the job of a
requested takeout retries until the export completes, which is a different
number with a different unit. Two properties called `interval` under one prefix
would be read for each other.

### Per deployment

The limit counts per deployment, which is the granularity the takeout code
already has. A takeout is of a deployment, the pending slot is per deployment,
and the console's export button is withdrawn per deployment. A service that runs
in two environments is two deployments, so each can be exported on its own
schedule. That is deliberate: the data of one environment is not the data of the
other, and a tenant exporting production must not be blocked by an export of
staging.

There is no per-tenant and no installation-wide takeout limit. Those are
different features, and this change does not add them.

### Measured from the request, not the result

The clock starts when the previous takeout was requested, which is the `created`
column, and not when it finished.

An export can run for the better part of an hour: `commandTimeoutMinutes` alone
is 45. Measuring from the end would stack the wait on top of that run, so a
deployment with a slow export would get far fewer than one takeout per interval.
Measuring from the request gives the plain reading of the setting: at most one
takeout per deployment per fifteen minutes, whatever happens in between.

### Every takeout counts

The newest takeout of the deployment sets the clock whatever its status:
finished, failed, or expired. A failed export still ran the command on the
machine and still spent the time, so it is exactly the case the limit is for. A
script that retries a failing export is the load the operator wants a brake on.

The cost of the rule is that a tenant whose export failed for a passing reason
waits out the interval before trying again. That is accepted here in exchange
for one rule that can be stated in a sentence. See the open questions.

### A takeout already running is not refused

The limit is checked after the existing short-circuit that hands back the
takeout in flight. A caller who asks again while an export runs gets that
export's row, as it does today, and never a refusal. Only a request that would
create a new takeout can be refused.

## Where the limit is checked

`TakeoutService.request(deployment, permissions)`. It is the one place a takeout
is created; the service-and-environment overload resolves its deployment and
calls it, and no job or sweep creates takeouts.

The order inside the method stays as it is, with the check added second to last:

1. the deployment is known, active, and not being undeployed
2. its service type supports a takeout
3. a pending takeout is handed back
4. **the interval since the newest takeout has passed**
5. `repository.create`

Step 4 sits after step 3 so a poll is never refused, and after steps 1 and 2 so
a request that is wrong for another reason is told that reason instead of being
told to wait for a takeout it could never have.

No lock and no transaction. Two concurrent requests can both pass step 4, and
the pending index catches the second one exactly as it does today: the create
throws `DuplicateKeyException`, and the caller is handed the takeout the winner
made. The limit does not need to be exact to the millisecond; it needs to stop a
stream of requests.

The count reads with `adminPermissions()`, the way `sweep` does. A takeout made
by another member of the tenant occupies the interval whether or not this caller
can see it.

The check reads the database rather than an in-process bucket, so it is not the
existing `RateLimiter`. That one holds its counts in memory, loses them on a
restart, and does not carry across controller nodes. Both are fine for the
sign-up limits, which are a brake on bulk from anonymous callers. Neither is
fine here: a restart would forgive the interval, and on more than one node each
node would allow its own takeout. The `created` column is already written, is
already indexed by the list query's ordering, and every node reads the same one.

## The refusal

`429 Too Many Requests`, with `Retry-After` in seconds and a body carrying
`ErrorCodes.RATE_LIMITED`, which is what `RateLimitedException` and
`ApiExceptionHandler.handleRateLimited` already produce. The message names the
wait:

```
a takeout of this deployment was requested 4 minutes ago, the next one can be requested in 11 minutes
```

`RateLimitedException` hardcodes one message today, and its documentation says
why: the sign-up limits must not tell an unauthenticated caller anything about
the address they submitted. That reason is the registration path's, not the
exception's. So the exception gains an optional message, defaulting to the
constant it uses now, the reason moves to `RegistrationRateLimiter` where it
belongs, and the handler renders `exception.message`. The sign-up responses do
not change.

Here the caller is authenticated and owns the deployment, so a specific message
costs nothing and saves the reader from guessing.

The console needs no change. `DeploymentExports.create` already routes a failed
request through `toErrorMessages`, which renders the backend's own message, and
`FormErrors` shows an error with no field as an alert above the table.

A refused request writes no activity log entry. Nothing happened to the
deployment, and the log records what did.

## Steps

### 1. The configuration

`blcks-base/.../SolidblocksTakeoutConfiguration.kt`: add

```kotlin
/**
 * The shortest time between two takeout requests of one deployment, measured from when the
 * previous one was requested. [Duration.ZERO] switches the limit off.
 */
val minimumRequestInterval: Duration = Duration.ofMinutes(15),
```

with an `init` block that requires it not to be negative, the way
`SolidblocksBaseConfiguration` refuses a blank root domain.

A `Duration` and not an `Int` of minutes, which is how the other four fields of
the class are written. An operator writes `15m` or `1h` and reads what it means,
and the local profile and the tests need values below a minute that whole
minutes cannot express. The four existing fields are not touched.

The class is already in the `@EnableConfigurationProperties` list of
`ModelConfiguration`, so nothing is registered.

### 2. The property

`blcks-controller/src/main/resources/application.yml`: `solidblocks.takeout` has
no block there at all today, so the whole type runs on its defaults. Add one
with the single property:

```yaml
  takeout:
    # How often one deployment may be exported. 0 switches the limit off.
    minimum-request-interval: ${BLCKS_TAKEOUT_MINIMUM_REQUEST_INTERVAL:15m}
```

`environments/modules/ansible/site.yml`: no change. A deployed environment sets
no variable and runs on the fifteen minutes.

`application-local.yml`: set `0`, beside the registration limits that are raised
there for the same reason. Every caller of a local backend is the same
developer, the seed and the e2e suite, and a limit written for tenants would
only get in their way. The limit itself is covered by the tests below.

### 3. The newest takeout

`TakeoutsRepository`: a reader for the one row the check needs.

```kotlin
/**
 * The deployment's most recent takeout whatever its status, or null when it has had none. The
 * list is ordered newest first, so this is its head.
 */
fun newest(
    deployment: DeploymentId,
    permissions: ResourcePermissions,
) = list(permissions, TAKEOUTS.DEPLOYMENT.eq(deployment.uuid), limit = 1).firstOrNull()
```

The base `list` already orders by `TAKEOUTS.CREATED.desc()` and already takes a
limit, so this adds a filter and nothing else.

### 4. The check

`TakeoutService`: a private method called from `request` between the pending
short-circuit and the create.

```kotlin
/**
 * @throws RateLimitedException when the deployment's previous takeout is younger than
 * [SolidblocksTakeoutConfiguration.minimumRequestInterval]. Reads with admin permissions: a
 * takeout another member of the tenant asked for occupies the interval just the same.
 */
private fun checkRequestInterval(deployment: DeploymentId) {
    val interval = takeoutConfiguration.minimumRequestInterval
    if (interval.isZero) return

    val newest = repository.newest(deployment, adminPermissions()) ?: return
    val age = Duration.between(newest.created, Instant.now())
    if (age >= interval) return

    logger.info { "refused a takeout of deployment ${deployment.uuid}, the previous one is ${age.toMinutes()} minutes old" }
    throw RateLimitedException(interval.minus(age), message = ...)
}
```

The log line names the deployment by its id, which is what every other line in
this service does, and carries no tenant, no service name and no caller.

### 5. The exception and the handler

`RateLimitedException`: a second constructor parameter `message: String =
MESSAGE`, passed to `RuntimeException`. Move the sentence about not naming the
limit out of the class documentation and into `RegistrationRateLimiter`, which
is what it is about.

`ApiExceptionHandler.handleRateLimited`: build the body from
`exception.message ?: RateLimitedException.MESSAGE` instead of the constant.
Nothing else about the response changes, `Retry-After` included.

### 6. Tests

`application-test.yml` sets `minimum-request-interval: 0`. Without it
`TakeoutServiceTest.a finished takeout frees the deployment for another one`
fails: it requests, runs the job, and requests the same deployment again inside
the same test, which the default would refuse. That test is about the pending
slot and not about the interval, so the profile it runs in has no interval, the
way that profile already runs the entity jobs at intervals no deployment would
use.

New `TakeoutRequestIntervalTest`, a `@BackendServiceTest` that sets
`solidblocks.takeout.minimum-request-interval=15m` through its own
`@TestPropertySource`:

* a second request of the same deployment right after the first finished is
  refused with `RateLimitedException`, and the wait it carries is under fifteen
  minutes and over none
* a request made while the first is still pending hands back that takeout and
  does not throw, which is the ordering of the check
* a second deployment of the same service in another environment is exported
  while the first is inside its interval, which is the scope of the limit
* a takeout that failed holds the interval as much as one that finished
* with the interval set to `0` the second request creates a second takeout

`TakeoutsRepositoryTest`: `newest` returns the most recent of several takeouts
of one deployment, returns null for a deployment that has had none, and does not
return another deployment's.

`ConfigurationBindingTest`: bind
`solidblocks.takeout.minimum-request-interval=7m` beside the two takeout
properties it already binds, and assert it. A test that a negative value fails
the context, next to it.

There is no controller test for the takeout endpoints and no e2e coverage of
takeouts, so neither gains a case here.

### 7. Documentation

`doc/GLOSSARY.md`, the **takeout** entry: add that a deployment can be exported
only so often, and name the setting rather than the number, the way the
environment entry is to name its limit.

## Verification

* `mise run dev:controller:test:unit` for the new test class, the repository
  test, the binding test, and the takeout tests that the test profile keeps
  passing.
* `mise run env:local:clean-start`, then request two takeouts of one deployment
  from the console. Both are accepted, because the local profile switches the
  limit off.
* Restart the local controller with
  `BLCKS_TAKEOUT_MINIMUM_REQUEST_INTERVAL=15m`, request a takeout of a deployed
  pages service, wait for it to finish, and request again. The console shows the
  message above, and the response carries `Retry-After` with the seconds left.
* Sign up in the same run to confirm the sign-up limits still answer their own
  message and not the takeout one.

## Not in this change

* A per-tenant or installation-wide takeout quota.
* A limit on how many archives a tenant may keep, or on their total size.
  Retention already expires them, and this plan does not touch it.
* Withdrawing the console's export button while the interval runs. The console
  would need the interval on the wire to compute when the button comes back, and
  a response field is a wider change than the refusal it would save. The reader
  gets the message and the wait.
* A limit on the admin API. An operator asking for a takeout is not the load
  this is about, but the check sits in the service, so it applies to every
  caller.

## Open questions

* Whether a failed takeout should hold the interval. Counting it is the simple
  rule and is what this plan does. The alternative is to measure from the newest
  takeout that was not failed, which lets a tenant retry a passing failure at
  once and lets a tenant with a reliably failing export retry without a pause.
  If the second is what an operator wants, it is a change to one query.
* Whether fifteen minutes is right. It is the number in the request. Nothing in
  the code or in an existing environment argues for another one, and the setting
  exists so the operator can pick.
