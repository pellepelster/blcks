# A rate limiter that can move to the database

A proposal. The **rate limits** of this application are counted by a token
bucket written by hand, held in one process, and lost on a restart. Replace the
engine underneath with [Bucket4j](https://bucket4j.com/), keep the buckets in
memory as they are today, and gain a supported path to counting them in
PostgreSQL later without rewriting anything that calls a limit.

The seam the application already has does not move. `RateLimit`,
`RateLimitKeys`, `RateLimitDecision` and `RateLimitedException` stay, the two
callers stay, and the backend becomes one bean.

## Why

Two limits exist or are planned. The sign-up endpoints limit per client address,
per submitted email address, and globally. A [takeout](takeout-limit.md) is to
be limited per deployment. Both count with `RateLimiter`, which holds its
buckets in a Caffeine map, and both therefore forgive what a caller spent when
the controller restarts, and would give each node its own buckets if there were
ever a second one.

That is acceptable today and is written down as such. It is not something the
application can change its mind about cheaply: the counting, the refill
arithmetic, the eviction policy and the wait it reports are all in one
hand-written class, and a durable backend would mean writing all of it again
against a table.

A library that treats the backend as a parameter removes that. The decision to
count in the database becomes a bean, taken when there is a reason to take it,
rather than a rewrite nobody schedules.

## The library

[Bucket4j](https://github.com/bucket4j/bucket4j), version 8.19.0, under the
Apache License 2.0, the same license as everything else on this classpath. It is
the token bucket implementation for the JVM, and the algorithm it implements is
the one `RateLimiter` implements now.

For JDK 17 and above the artifacts carry the JDK in the name. This repository
builds on a JDK 21 toolchain, so:

| Artifact | What for |
|---|---|
| `com.bucket4j:bucket4j_jdk17-core` | the bucket and its arithmetic |
| `com.bucket4j:bucket4j_jdk17-caffeine` | buckets in a Caffeine map, which is where they are today |
| `com.bucket4j:bucket4j_jdk17-postgresql` | buckets in a table, later |

Caffeine is already a dependency of `blcks-controller`, and PostgreSQL is
already the database, so neither backend brings anything new to run. There is no
Redis anywhere in this repository, which is why the durable option worth having
is the SQL one.

### Why not the others

* **Resilience4j** has a rate limiter, and it is in memory only. It has no
  distributed or durable backend at all, so it answers the smaller half of the
  question and none of the larger one.
* **Spring Cloud Gateway's request rate limiter** counts in Redis and is
  configured per route. The limits here are inside service methods and keyed on
  a deployment and an email address, not on a URL, and Redis would be a new
  thing to operate.
* **`bucket4j-spring-boot-starter`** is a separate community project that drives
  Bucket4j from a filter and configures limits by URL pattern. Same mismatch:
  these limits are not per URL. Use the library directly.
* **Counting in a table by hand** is what the first draft of the takeout plan
  did, and it is what this proposal exists to avoid doing twice.

## What is replaced, and what is not

Only the engine. Everything the application says about a limit stays as it is.

**Stays, unchanged:**

* `RateLimit`, the pair an operator configures. It is already the shape both
  `RegistrationProperties` and the takeout configuration use.
* `RateLimitDecision`, `Allowed` or `Refused(retryAfter)`. Every caller reads
  this and nothing else.
* `RateLimitedException` and `ApiExceptionHandler`, which turn a refusal into a
  429 with `Retry-After`.
* `RegistrationRateLimiter` and the planned `TakeoutRateLimiter`, which compose
  limiters and decide what to say. Not a line of either changes.

**Stays, and matters more than before:**

`RateLimitKeys`, which salts and hashes an email address and a client address
before either reaches a bucket. In memory that keeps PII out of a heap dump. In
a table it would keep PII out of the database, where it would otherwise sit at
rest under an operator's backups. The class was written for the first reason and
turns out to be what makes the second backend safe to switch on. Bucket4j's
`PrimaryKeyMapper.STRING` takes the hash as the primary key as it is.

**Replaced:**

`RateLimiter`, the class. Its public surface is one method, `tryConsume(key):
RateLimitDecision`, and that surface does not change. Its body becomes:

```kotlin
class RateLimiter(
    limit: RateLimit,
    private val proxyManager: ProxyManager<String>,
) {
    private val configuration =
        BucketConfiguration.builder()
            .addLimit(Bandwidth.builder().capacity(limit.capacity.toLong()).refillGreedy(limit.capacity.toLong(), limit.window).build())
            .build()

    fun tryConsume(key: String): RateLimitDecision {
        val probe = proxyManager.getProxy(key) { configuration }.tryConsumeAndReturnRemaining(1)
        return if (probe.isConsumed) {
            RateLimitDecision.Allowed
        } else {
            RateLimitDecision.Refused(Duration.ofNanos(probe.nanosToWaitForRefill))
        }
    }
}
```

`refillGreedy` spreads the refill evenly over the window, which is what the
hand-written bucket does, and a new key starts full, which is also what it does.
`ConsumptionProbe.nanosToWaitForRefill` is the wait the refusal reports, which
is what `Retry-After` is built from today. So the observable behaviour of both
limits is the one they have now.

## The two backends

The `ProxyManager<String>` is the whole difference. One interface, one bean, the
same `getProxy(key) { configuration }` call above whichever implements it.

### Now: Caffeine

```kotlin
CaffeineProxyManager(
    Caffeine.newBuilder().maximumSize(RateLimiter.DEFAULT_MAXIMUM_KEYS),
    ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(...),
)
```

The size cap stays and for the same reason: the keys of the sign-up limits come
from outside, so the map has to be bounded.

The expiry improves. `RateLimiter` drops a key that has not been touched for a
whole window, and its own documentation notes the risk that eviction under the
size cap forgets what a key spent. Bucket4j's strategy keeps a bucket exactly
until it would be full again, so a bucket is never dropped while it still owes
somebody a wait. That is the policy the current code approximates.

### Later: PostgreSQL

```kotlin
Bucket4jPostgreSQL.selectForUpdateBasedBuilder(dataSource)
    .primaryKeyMapper(PrimaryKeyMapper.STRING)
    .build()
```

The builder takes the `DataSource` this application already has. Bucket4j offers
two locking strategies for PostgreSQL, `SELECT FOR UPDATE` and
`pg_advisory_xact_lock`; the first is the default choice and takes one round
trip fewer.

It needs a table, which is a Liquibase changeset like any other:

```sql
create table rate_limit_buckets (
    id varchar(255) primary key,
    state bytea,
    expires_at bigint
);
```

A check then costs a locked row and a handful of round trips. That is
affordable here precisely because of what these limits guard: a sign-up, which
makes a Keycloak user and sends mail, and a takeout, which dumps a database to
an archive. Both are rare and both are far more expensive than the check. A
limit on something served thousands of times a second would not be a candidate
for this backend, and this application has none.

Two costs come with it and should be named rather than discovered. Expired rows
have to be removed by something, so the table needs a sweep, which this
application has a pattern for already. And a bucket in a table is a write on a
path that is currently read-only, so a database that is down stops refusing
rather than stops allowing, and the failure mode has to be chosen.

Switching is a bean, and nothing above it knows which one it got.

## What this changes for the two limits

Nothing about how either behaves, and nothing about how either is configured.

The [takeout limit](takeout-limit.md) does not depend on this proposal. Its
design is a `RateLimit` in `SolidblocksTakeoutConfiguration`, a
`TakeoutRateLimiter`, and one call to `tryConsume`. That call reads the same
either way, so the takeout limit can ship before this change or after it.

They should not ship together. A dependency swap under two existing callers and
a new limit on a new endpoint are two different things to review, and mixing
them makes both harder to revert.

## Steps

### 1. The dependency

`gradle/libs.versions.toml`: a `bucket4j` version and the two artifacts the
controller needs, `bucket4j_jdk17-core` and `bucket4j_jdk17-caffeine`. The
catalog holds only the Spring Boot BOM today, so these are its first real
entries and the version is pinned there rather than in a build file.

`blcks-controller/build.gradle.kts`: both as `implementation`. The PostgreSQL
artifact is not added until it is used.

### 2. The limiter

Rewrite the body of `RateLimiter` as above. Its constructor takes the
`ProxyManager<String>` instead of building a Caffeine cache itself, so the
backend is chosen outside the class and the class no longer names Caffeine.

Keep `DEFAULT_MAXIMUM_KEYS` and the documentation that says why the map is
bounded, because it is still bounded for the same reason. Replace the paragraph
about holding a bucket as the time it would be empty until: that arithmetic is
now the library's, and the class should not describe an implementation it no
longer has.

### 3. The backend bean

A `RateLimitBackend` in `backend/ratelimit` that builds the
`CaffeineProxyManager`, with the two sentences that say why it is in memory and
what a durable backend would change. One place to read, and one place to change.

`RegistrationRateLimiter` builds five `RateLimiter`s and would now pass the
proxy manager to each. A `ProxyManager` holds the buckets of every key given to
it, and the five limits must not share a map, so each limiter gets its own
manager from the backend rather than all five sharing one. The bean is
therefore a factory, `backend.create(limit)`, not a single manager.

### 4. The tests

`RateLimiterTest` moves time rather than waiting for it, through a `nanoTime`
parameter. Bucket4j carries the same idea as `TimeMeter`, and a `ProxyManager`
takes one through `ClientSideConfig.getDefault().withClientClock(...)`, so the
test keeps its shape: the fake clock moves from the constructor to the client
config. Its assertions are on `RateLimitDecision` and do not change at all.

Confirm this first. It is the one part of the swap that the public
documentation describes but that this repository has not exercised, and the
test suite is worth less if the clock has to become real.

`RegistrationRateLimiterTest` constructs its limiter from a properties object
and asserts on the exception. It does not change.

### 5. Documentation

`doc/architecture/CODE.md` names Caffeine as how a local cache is declared. Add
that the rate limit buckets are Caffeine too but are not a `@Cacheable` cache,
that they are held through Bucket4j, and that the backend is one bean.

## Verification

* `mise run dev:controller:test:unit` for `RateLimiterTest`,
  `RateLimitKeysTest`, `RegistrationRateLimiterTest` and
  `RegisterControllerTest`. The last is what proves the endpoints still refuse
  where they refused before.
* Sign up past the limit against the local stack with the deployed numbers in
  place, and read the `Retry-After` of the refusal. It should be the same
  number the current build gives for the same sequence.
* A licence and size check of what the two artifacts pull in. `bucket4j_jdk17-core`
  has no dependencies of its own, and the Caffeine module adds only Caffeine,
  which is already here.

## Not in this change

* Switching either limit to the database. This makes it a bean rather than a
  rewrite; it does not make the decision.
* The table, the changeset and the sweep that a database backend needs. They
  belong to the change that turns it on.
* Any new limit. The takeout limit is its own plan.
* Removing `RateLimitKeys`. It is what keeps an email address out of the bucket,
  and it matters more once a bucket can be a row.

## Open questions

* Whether a durable rate limit is wanted at all. A restart forgiving a wait is
  cheap for a sign-up and less obviously cheap for a takeout, which costs a
  machine's time. This proposal is worth making whatever the answer, because it
  is what makes the answer changeable, but the answer decides whether the
  PostgreSQL module is ever added.
* What a database backend should do when the database is unreachable. Refusing
  every limited request turns a database outage into an outage of sign-up and
  takeouts; allowing every one drops the limit exactly when something is
  already wrong. The Caffeine backend cannot fail this way, so the question
  only arrives with the table.
* Whether the five sign-up limits each want their own `ProxyManager`, as
  proposed above, or one manager with the limit name prefixed onto the key. The
  first is simpler to reason about and costs five maps; the second is one map
  and one eviction policy for limits with different windows.
