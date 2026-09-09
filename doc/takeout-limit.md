# Takeout request limit

A plan. A **deployment** takes at most one **takeout** every fifteen minutes.
The limit is **configuration**, so an operator can raise it, lower it, or set it
out of the way. A request that comes too soon is refused with the wait, and
nothing is created.

The limit is counted in memory by the `RateLimiter` the sign-up endpoints
already use. It is a second user of that framework, not a second framework.

Which engine counts the buckets is not part of this plan. `tryConsume` reads the
same whether it is the hand-written bucket or the Bucket4j one proposed in
[a rate limiter that can move to the database](rate-limiting-backend.md), so
this limit can ship before that change or after it. It should not ship with it.

The words are the ones in the [glossary](GLOSSARY.md): *takeout*, *deployment*,
*service*, *environment*, *tenant*.

## Why

A takeout is the most expensive thing a tenant can ask for. It runs a command on
the machine of the deployment, a database dump for a PostgreSQL standalone, it
streams the result into an archive, and it keeps that archive in the tenant's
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

One `RateLimit`, the pair the sign-up limits are already written as: how many
attempts a key holds, and the window the bucket refills over.

| Property | Default |
|---|---|
| `solidblocks.takeout.request-limit.capacity` | `1` |
| `solidblocks.takeout.request-limit.window` | `15m` |

One attempt per fifteen minutes, and no burst: with a capacity of one, the
`RateLimiter`'s burst allowance is `interval * (capacity - 1)`, which is zero.
So the bucket is exactly "once every fifteen minutes", with no way to save two
up by staying quiet.

Nothing is written in `application.yml`. The defaults in the Kotlin class are
the whole configuration, which is how `RegistrationProperties` is already
arranged, and an environment that wants other numbers overrides
`solidblocks.takeout.request-limit.*` in its own profile. There is no new
`BLCKS_` variable, because no deployed environment needs one to run the default.

An operator who wants the limit out of the way raises the capacity rather than
setting a zero, which `RateLimit` refuses. That is the idiom
`application-local.yml` already uses for the five sign-up limits, and the same
lines are added there for this one.

### Per deployment

The key is the deployment's id. That is the granularity the takeout code already
has: a takeout is of a deployment, the pending slot is per deployment, and the
console's export button is withdrawn per deployment. A service that runs in two
environments is two deployments, so each can be exported on its own schedule.
That is deliberate. The data of one environment is not the data of the other,
and a tenant exporting production must not be blocked by an export of staging.

The id goes into the bucket as it is, without passing through `RateLimitKeys`.
That class exists to keep PII out of the map: an email address and a client
address are what a person is, so they are salted and hashed. A deployment id is
already an opaque identifier of a row, it is in the logs of this service
already, and hashing it would buy nothing.

There is no per-tenant and no installation-wide takeout limit. Those are
different features, and this change does not add them.

### What the bucket spends, and when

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
  so this is not a setting; refunding failures would mean not using the bucket.
* **A request handed the takeout already in flight costs nothing.** The check
  sits after that short-circuit, so a caller who asks again while an export runs
  gets that export's row, as it does today, and never a refusal.

Two more, smaller:

* A request that spends a token and then loses the pending-index race spends it
  for nothing. The caller is handed the winner's takeout, which is the outcome
  it wanted, and the next window it waits is its own.
* A refusal costs nothing. `RateLimiter` leaves the bucket alone when it refuses,
  so a caller who keeps asking does not push its own wait further out.

### What in-memory costs

The buckets live in one process and are lost on a restart, like every other
cache of this application (see [CODE.md](architecture/CODE.md)). Two things
follow, and both are already true of the sign-up limits:

* **A restart forgives the wait.** A controller that restarts inside the window
  lets the next takeout through. The limit is a brake on bulk, not an audited
  quota, which is the sentence `RegistrationRateLimiter` already carries.
* **A second controller node would give each its own bucket**, so the effective
  limit would be one takeout per window per node. The controller runs as one
  node today, and [multi-node scheduling](controller-scheduler-multi-node.md) is
  a proposal rather than a decision. When that is decided, both limits move
  together; this adds no debt the sign-up limits do not already carry.

Neither is worth a table to avoid. The wait exists so that a loop cannot run a
machine flat, and a loop does not restart the controller.

## Where the limit is checked

A `TakeoutRateLimiter`, beside the takeout code in `backend/takeout`, the way
`RegistrationRateLimiter` sits beside the sign-up code it limits. It holds the
one `RateLimiter`, turns a refusal into the exception with the message, and is
the only thing that knows a takeout is limited at all.

`TakeoutService.request(deployment, permissions)` calls it. That is the one
place a takeout is created; the service-and-environment overload resolves its
deployment and calls this one, and no job or sweep creates takeouts.

The order inside the method stays as it is, with the check added second to last:

1. the deployment is known, active, and not being undeployed
2. its service type supports a takeout
3. a pending takeout is handed back
4. **a token is spent, or the request is refused**
5. `repository.create`

Step 4 sits after step 3 so a poll never spends a token, and after steps 1 and 2
so a request that is wrong for another reason is told that reason instead of
being told to wait for a takeout it could never have had.

`RateLimiter.tryConsume` is atomic per key, so two requests that arrive together
spend two tokens and never the same one. With a capacity of one that means the
second is refused, and the pending index remains the backstop it is today.

## The refusal

`429 Too Many Requests`, with `Retry-After` in seconds and a body carrying
`ErrorCodes.RATE_LIMITED`, which is what `RateLimitedException` and
`ApiExceptionHandler.handleRateLimited` already produce. The message names the
wait:

```
a takeout of this deployment was requested recently, the next one can be requested in 11 minutes
```

The console needs no change. `DeploymentExports.create` already routes a failed
request through `toErrorMessages`, which renders the backend's own message, and
`FormErrors` shows an error with no field as an alert above the table.

A refused request writes no activity log entry. Nothing happened to the
deployment, and the log records what did.

## Can the sign-up limits share this?

They already do. `backend/ratelimit` holds `RateLimit`, `RateLimiter`,
`RateLimitDecision` and `RateLimitKeys`, and not one of them mentions
registration. `RegistrationRateLimiter` is the registration-specific
composition: five limiters, three checks per request, one message.
`TakeoutRateLimiter` is the same shape with one limiter and one key. So the
takeout limit needs no new mechanism, and the honest finding is that there is
little left to unify.

Two things are genuinely shared and are part of this change. One is not, and is
better left alone.

### Move `RateLimit` to `blcks-base` (worth doing)

`SolidblocksTakeoutConfiguration` lives in `blcks-base`, and `RateLimit` lives
in `blcks-controller`. `blcks-base` cannot see `blcks-controller`, so as things
stand a `Solidblocks*Configuration` cannot carry a limit at all, and the takeout
setting would have to be a bare `Duration` that the controller rebuilds a
`RateLimit` from. That would leave two ways of writing down the same idea.

`RateLimit` is a value type: two fields, an `init` that checks them, and
`java.time.Duration` as its only import. Moving it to `blcks-base` beside the
other configuration types adds no dependency to that module, which has neither
Caffeine nor anything else this needs. `RateLimiter`, `RateLimitKeys` and
`RateLimitDecision` stay in the controller, where the cache belongs.

For the sign-up limits this is one changed import in `RegistrationProperties`
and in two tests, and no behavior at all. What it buys is that a limit is one
shape wherever it is configured: two values under a name of its own, in a
`Solidblocks*Configuration` or in `RegistrationProperties` alike, and
`ConfigurationBindingTest` already tests that shape once and can test it again
the same way.

### Let `RateLimitedException` carry its own message (worth doing)

The exception hardcodes one message today, and its documentation gives the
reason: naming the limit would tell an unauthenticated caller something about
the address they submitted. That reason is true, and it is the sign-up path's,
not the exception's. A takeout caller is authenticated and owns the deployment,
so the specific wait costs nothing and saves the reader from guessing.

So the exception takes `message: String = MESSAGE`, the handler renders
`exception.message`, and the sentence about not naming the limit moves into
`RegistrationRateLimiter`, next to the `enforce` that deliberately says nothing.
The sign-up responses do not change by a character.

The sign-up path benefits here too, if only in the reading: what is now a
property of a shared exception becomes a documented choice of the one call site
that needs it.

### Do not extract a shared `enforce` (deliberately not done)

The obvious next step is to pull `RegistrationRateLimiter.enforce`, which logs
and turns a `Refused` into the exception, into the framework so both callers
use it. It should not be pulled.

It is eight lines, it would have two callers, and the two want different things
from it. Registration logs the endpoint and which of its three limits refused,
and must name neither the caller nor the address. The takeout logs the
deployment id, and its message names the wait. A shared helper would take both
of those as parameters and would be longer than the code it replaced, while
making it easier to give the sign-up endpoints a message that says too much.

The framework is already the shared part. Two call sites that each spend four
lines wiring it up is the right amount of duplication.

## Steps

### 1. `RateLimit` moves

Move `blcks-controller/.../backend/ratelimit/RateLimit.kt` to
`blcks-base/src/main/kotlin/de/solidblocks/base/ratelimit/RateLimit.kt`, package
`de.solidblocks.base.ratelimit`. The class itself does not change.

Three files import it by its old package and need the new one:
`RegistrationProperties`, `RegistrationRateLimiterTest` and
`ConfigurationBindingTest`. Two more, `RateLimiter` and `RateLimiterTest`, share
its package today and so import nothing; they need an import added. Nothing else
in the repository names the type.

### 2. The configuration

`blcks-base/.../SolidblocksTakeoutConfiguration.kt`: add

```kotlin
/**
 * How often one deployment may be exported, counted per deployment and held in memory (see
 * TakeoutRateLimiter). A capacity of one and a window of fifteen minutes is one takeout every
 * fifteen minutes with nothing saved up; raise the capacity to put the limit out of the way.
 */
val requestLimit: RateLimit = RateLimit(capacity = 1, window = Duration.ofMinutes(15)),
```

`RateLimit` validates itself, so the class needs no `init` of its own. Nothing
goes into `application.yml`, and `environments/modules/ansible/site.yml` does not
change: a deployed environment runs on the default.

The class is already in the `@EnableConfigurationProperties` list of
`ModelConfiguration`, so nothing is registered.

### 3. The limiter

New `blcks-controller/.../backend/takeout/TakeoutRateLimiter.kt`, a `@Component`
taking `SolidblocksTakeoutConfiguration`, holding one
`RateLimiter(configuration.requestLimit)`, with one method:

```kotlin
/**
 * Spends this deployment's allowance for a takeout.
 *
 * @throws RateLimitedException when it has none left, carrying how long until it does. The id
 * is the key as it is: it names a row, not a person, so it needs no digest.
 */
fun checkRequest(deployment: DeploymentId) {
    val decision = limiter.tryConsume(deployment.uuid.toString())
    if (decision is RateLimitDecision.Refused) {
        log.info { "refused a takeout of deployment ${deployment.uuid}, ${decision.retryAfter.toMinutes()} minutes left" }
        throw RateLimitedException(decision.retryAfter, message = ...)
    }
}
```

The log line names the deployment by its id, which is what every other line in
this service does, and carries no tenant, no service name and no caller.

### 4. The check

`TakeoutService`: inject `TakeoutRateLimiter` and call `checkRequest(deployment)`
between the pending short-circuit and `repository.create`, in the order set out
above. No other change to the service, and no new import of `Duration` or
`Instant`: the limiter owns the arithmetic.

### 5. The exception and the handler

`RateLimitedException`: a second constructor parameter `message: String =
MESSAGE`, passed to `RuntimeException`. Move the sentence about not naming the
limit out of the class documentation and into `RegistrationRateLimiter`.

`ApiExceptionHandler.handleRateLimited`: build the body from
`exception.message ?: RateLimitedException.MESSAGE` instead of the constant.
Nothing else about the response changes, `Retry-After` included.

### 6. The profiles

`application-local.yml`: a `takeout.request-limit` with a high capacity, beside
the five sign-up limits that are raised there for the same reason, and the same
comment applies. Every caller of a local backend is the same developer, the seed
and the e2e suite, and a limit written for tenants would only get in their way.

`application-test.yml`: the same, and it is not optional.
`TakeoutServiceTest.a finished takeout frees the deployment for another one`
requests, runs the job, and requests the same deployment again inside one test,
which a capacity of one refuses. That test is about the pending slot and not
about the interval, so the profile it runs in gets a capacity nothing reaches,
the way that profile already runs the entity jobs at intervals no deployment
would use.

### 7. Tests

`TakeoutRateLimiterTest`, a plain unit test with no Spring, built the way
`RegistrationRateLimiterTest` is: construct the limiter from a
`SolidblocksTakeoutConfiguration` with the limit the case wants.

* a second request for one deployment inside the window throws
  `RateLimitedException`, and the `retryAfter` it carries is above zero and at
  most the window
* another deployment is not held back by the first one
* a refusal spends nothing: after being refused, the wait a second refusal
  reports has not grown
* with a capacity of two, two requests pass and the third does not

`RateLimiter` takes its clock as a parameter, so a case that proves the bucket
refills belongs in `RateLimiterTest`, which covers it already. This test does
not move time.

`TakeoutServiceTest`: one case that the ordering holds, since that is the part
the limiter cannot see. With the limit at a capacity of one, requesting twice
while the first is pending returns the same takeout and does not throw, so the
short-circuit runs before the bucket.

`ConfigurationBindingTest`: bind
`solidblocks.takeout.request-limit.capacity` and `.window`, and assert both. The
test already makes this point for the sign-up limits, that a limit is two values
under a name of its own and a mistyped key binds nothing, so the new case sits
next to that one and reads the same.

There is no controller test for the takeout endpoints and no e2e coverage of
takeouts, so neither gains a case here.

### 8. Documentation

`doc/GLOSSARY.md`, the **takeout** entry: add that a deployment can be exported
only so often, and name the setting rather than the number, the way the
environment entry is to name its limit.

## Verification

* `mise run dev:controller:test:unit` for the new limiter test, the binding
  test, the sign-up tests that the moved `RateLimit` touches, and the takeout
  tests that the test profile keeps passing.
* `mise run env:local:clean-start`, then request two takeouts of one deployment
  from the console. Both are accepted, because the local profile raises the
  capacity.
* Restart the local controller with the default limit, request a takeout of a
  deployed pages service, wait for it to finish, and request again. The console
  shows the message above, and the response carries `Retry-After` with the
  seconds left.
* Sign up in the same run to confirm the sign-up limits still answer their own
  message and not the takeout one.

## Not in this change

* A per-tenant or installation-wide takeout limit. Either is one more
  `RateLimiter` with a different key, which is why the shape above is worth
  keeping tidy, but neither is asked for.
* A limit that survives a restart or holds across nodes. Both limits are in
  memory, and multi-node is an open proposal that will move them together.
* A limit on how many archives a tenant may keep, or on their total size.
  Retention already expires them, and this plan does not touch it.
* Withdrawing the console's export button while the wait runs. The console would
  need the window on the wire to know when the button comes back, and a response
  field is a wider change than the refusal it would save. The reader gets the
  message and the wait.
* A limit on the admin API. An operator asking for a takeout is not the load
  this is about, but the check sits in the service, so it applies to every
  caller.

## Open questions

* Whether fifteen minutes is right. It is the number in the request. Nothing in
  the code or in an existing environment argues for another one, and the setting
  exists so the operator can pick.
* Whether a restart forgiving the wait is acceptable. It is what the sign-up
  limits do, and a takeout costs a machine's time rather than a Keycloak user
  and an email, so the answer is not obviously the same one. If it is not, the
  limit needs a durable store, and that is a different plan.
