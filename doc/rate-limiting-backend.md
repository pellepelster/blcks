# A rate limiter that can move to the database

Every **rate limit** of this application is counted by [Bucket4j](https://bucket4j.com/).
The buckets are held in memory, in Caffeine, as they were before. What changed is
that the backend is now a parameter: counting them in PostgreSQL instead would
replace one assignment rather than a class.

The seam the application had did not move. `RateLimit`, `RateLimitKeys`,
`RateLimitDecision` and `RateLimitedException` stayed, and so did both callers.

## Why

Two limits exist. The sign-up endpoints limit per client address, per submitted
email address, and globally. A [takeout](takeout-limit.md) is limited per
deployment. Both count with `RateLimiter`, and both therefore forgive what a
caller spent when the controller restarts, and would give each node its own
buckets if there were ever a second one.

That is acceptable and is written down as such. It was not something the
application could change its mind about cheaply: the counting, the refill
arithmetic, the eviction policy and the wait it reports were all in one
hand-written class, and a durable backend would have meant writing all of it
again against a table.

A library that treats the backend as a parameter removes that. The decision to
count in the database is now a bean, taken when there is a reason to take it,
rather than a rewrite nobody schedules.

## The library

Bucket4j 8.19.0, under the Apache License 2.0, the same license as everything
else on this classpath. For JDK 17 and above the artifacts carry the JDK in the
name, and this repository builds on a JDK 21 toolchain:

| Artifact | What for |
|---|---|
| `com.bucket4j:bucket4j_jdk17-core` | the bucket and its arithmetic |
| `com.bucket4j:bucket4j_jdk17-caffeine` | the buckets in a Caffeine map, which is where they are |
| `com.bucket4j:bucket4j_jdk17-postgresql` | the buckets in a table, not added yet |

Caffeine was already a dependency of `blcks-controller`, and PostgreSQL is
already the database, so neither backend brings anything new to run. There is no
Redis in this repository, which is why the durable option worth having is the
SQL one.

### Why not the others

* **Resilience4j** has a rate limiter, and it is in memory only. No distributed
  or durable backend at all, so it answers the smaller half of the question and
  none of the larger one.
* **Spring Cloud Gateway's request rate limiter** counts in Redis and is
  configured per route. These limits are inside service methods and keyed on a
  deployment and an email address, not on a URL, and Redis would be a new thing
  to operate.
* **`bucket4j-spring-boot-starter`** is a separate community project that drives
  Bucket4j from a filter and configures limits by URL pattern. Same mismatch.
* **Counting in a table by hand** was the first draft of the takeout limit, and
  is what this exists to avoid doing twice.

## What changed, and what did not

**Unchanged:** `RateLimitDecision`, `RateLimitedException` and its handler,
`RegistrationRateLimiter`, and every test of the sign-up limits. The five
sign-up limits refuse where they refused before and answer the same thing.

**Unchanged, and load-bearing for what comes next:** `RateLimitKeys`, which
salts and hashes an email address and a client address before either reaches a
bucket. In memory that keeps PII out of a heap dump. In a table it would keep
PII out of the database, where it would otherwise sit at rest under an
operator's backups. It was written for the first reason and turns out to be what
makes the second backend safe to switch on. Bucket4j's `PrimaryKeyMapper.STRING`
takes the hash as the primary key as it is.

**Moved:** `RateLimit`, from `blcks-controller` to `blcks-base`. It is a value
type whose only import is `java.time.Duration`, and `blcks-base` is where the
configuration types live. Without the move a `Solidblocks*Configuration` could
not carry a limit at all, and the takeout setting would have had to be a bare
`Duration` that the controller rebuilt a `RateLimit` from, leaving two ways of
writing down one idea. For the sign-up limits this was one changed import.

**Given a message:** `RateLimitedException`. It hardcoded one, and its
documentation gave the reason: naming the limit would tell an unauthenticated
caller something about the address they submitted. That reason is the sign-up
path's, not the exception's, so it moved into `RegistrationRateLimiter` next to
the `enforce` that deliberately says nothing. A takeout caller is authenticated
and owns the deployment, so its refusal names the wait.

**Replaced:** the body of `RateLimiter`. Its one method keeps its signature, so
nothing above it changed. The bucket is one bandwidth with a greedy refill,
which spreads the tokens evenly across the window rather than releasing them all
at the end of it, and that is what the hand-written bucket did.
`ConsumptionProbe.getNanosToWaitForRefill` is the wait a refusal reports, which
is what `Retry-After` was already built from.

### Not done on purpose: a shared `enforce`

Both `RegistrationRateLimiter` and `TakeoutRateLimiter` turn a `Refused` into
the exception with a log line. Pulling that into the framework was considered
and rejected. It is eight lines with two callers that want different things:
registration logs which of its three limits refused and must name neither the
caller nor the address, while the takeout logs a deployment id and its message
names the wait. A shared helper would take both of those as parameters and be
longer than the code it replaced, while making it easier to give the sign-up
endpoints a message that says too much.

The framework is the shared part. Two call sites that each spend four lines
wiring it up is the right amount of duplication.

## The clock is now a wall clock

Bucket4j refuses a `TimeMeter` that is not wall-clock based behind a
`ProxyManager`, and it is right to: a bucket that a second reader could pick up
has to carry timestamps that mean the same thing to both, and `System.nanoTime`
is a counter that means nothing outside its own process. The hand-written bucket
used `nanoTime`, so this changed.

It is the price of a backend that can be swapped, and it is worth naming rather
than discovering. A monotonic counter is immune to the host's clock being set; a
wall clock is not, so a clock set backwards now extends a wait and one set
forwards forgives it. Hosts running NTP slew rather than step, and both limits
are brakes rather than audited quotas, so this is a fair trade. It also means
the buckets could not have moved to a table at all while they were counted in
`nanoTime`.

`RateLimiterTest` still moves time rather than waiting for it. Its fake clock
went from a `() -> Long` parameter to a `TimeMeter` that declares itself
wall-clock based, which is a fair claim: it stands in for one, and nothing in
that test reads a real clock.

## The two backends

The `ProxyManager<String>` is the whole difference. One interface, the same
`getProxy(key) { configuration }` call above whichever implements it.

### Now: Caffeine

Built inside `RateLimiter`, so the class that knows what a limit is also knows
where its buckets are, and there is one place to change. The size cap stays and
for the same reason: the keys of the sign-up limits come from outside, so the
map has to be bounded.

The expiry improved. The hand-written bucket dropped a key that had not been
touched for a whole window, and its own documentation noted the risk that
eviction under the size cap forgets what a key spent.
`ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ZERO)`
keeps a bucket exactly until it would be full again and not a moment longer, so
a bucket is never dropped while it still owes somebody a wait, and never held
once it is indistinguishable from a fresh one.

### Later: PostgreSQL

```kotlin
Bucket4jPostgreSQL.selectForUpdateBasedBuilder(dataSource)
    .primaryKeyMapper(PrimaryKeyMapper.STRING)
    .build()
```

The builder takes the `DataSource` this application already has. Bucket4j offers
two locking strategies for PostgreSQL, `SELECT FOR UPDATE` and
`pg_advisory_xact_lock`; the first takes one round trip fewer.

It needs a table, which is a Liquibase changeset like any other:

```sql
create table rate_limit_buckets (
    id varchar(255) primary key,
    state bytea,
    expires_at bigint
);
```

A check would then cost a locked row and a handful of round trips. That is
affordable here precisely because of what these limits guard: a sign-up, which
makes a Keycloak user and sends mail, and a takeout, which dumps a database to
an archive. Both are rare and both are far more expensive than the check. A
limit on something served thousands of times a second would not be a candidate
for this backend, and this application has none.

Two costs come with it and should be named rather than discovered. Expired rows
have to be removed by something, so the table needs a sweep, which this
application has a pattern for already. And a bucket in a table is a write on a
path that is read-only today, so a database that is down would stop refusing
rather than stop allowing, and that failure mode has to be chosen.

## Not part of this change

* Switching either limit to the database. This made it a bean rather than a
  rewrite; it did not make the decision.
* The table, the changeset and the sweep that a database backend needs. They
  belong to the change that turns it on.
* Removing `RateLimitKeys`. It is what keeps an email address out of the bucket,
  and it matters more once a bucket can be a row.

## Open questions

* Whether a durable rate limit is wanted at all. A restart forgiving a wait is
  cheap for a sign-up and less obviously cheap for a takeout, which costs a
  machine's time. This change was worth making whatever the answer, because it
  is what makes the answer changeable, but the answer decides whether the
  PostgreSQL module is ever added.
* What a database backend should do when the database is unreachable. Refusing
  every limited request turns a database outage into an outage of sign-up and
  takeouts; allowing every one drops the limit exactly when something is already
  wrong. The Caffeine backend cannot fail this way, so the question only arrives
  with the table.
