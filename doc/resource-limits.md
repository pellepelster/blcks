# Resource limits

Two counts are **configuration** instead of code: how many **environments** one
**tenant** may hold, and how many **servers** one environment may hold. The
operator sets both for the whole installation. There is no per-tenant plan.

The words are the ones in the [glossary](GLOSSARY.md): *tenant*, *environment*,
*server*, *service*, *deployment*.

## Why

The environment limit is a business rule, not a fact of the code. An operator
who runs a private installation, or a test environment, must be able to change
it without a rebuild. It belongs beside the other numbers an operator sets, such
as the registration rate limits.

Every server is a billed machine at a provider, so the server limit gives the
operator a ceiling on what one tenant can spend.

Both are global. A per-tenant plan needs a column, an admin endpoint and a
console view.

## The configuration

`SolidblocksLimitsConfiguration` in `blcks-base`, bound to the prefix
`solidblocks.limits`.

| Property | Default | Environment variable |
|---|---|---|
| `solidblocks.limits.environments-per-tenant` | `1` | `BLCKS_MAX_ENVIRONMENTS_PER_TENANT` |
| `solidblocks.limits.servers-per-environment` | `2` | `BLCKS_MAX_SERVERS_PER_ENVIRONMENT` |

The defaults are the production numbers. A tenant keeps the environment it
registered with and adds none, and each environment runs at most two
server-backed services.

Both values must be at least `1`, refused at startup. A value of `0` is an
installation no tenant can register with, which is a misconfiguration rather
than a setting.

There is no "unlimited" value. An operator who wants no practical ceiling sets a
large number.

### The limits apply to production only for now

Every environment that is not production raises the numbers, so a limit only
bites where it is meant to:

| Where | How |
|---|---|
| Local stack, e2e suite | `application-local.yml` sets both to `100` |
| Integration tests, controller | `application-test.yml` sets both to `100` |
| Integration tests, model | `model-test.properties`, read by `ModelTestConfiguration` |
| Deployed, not production | `site.yml` passes `100` unless `blcks_environment == 'prod'` |
| Deployed production | sets neither variable and gets the defaults above |

A test of a limit has to reach it, so those tests pin their own small numbers
through `@TestPropertySource`, which takes precedence over all of the above.

## What counts

A resource counts while it holds something.

**Environments**: the ones that are not deleted. A deleted environment holds no
bucket, no network and no jobs, so it takes no slot.

**Servers**: the environment servers whose `deleted` is null. A server whose
deletion was asked for but is not finished still holds a machine, so it counts -
the rule the server jobs use.

Both counts read with admin permissions. A slot is taken by a resource the
caller cannot see just as much as by one it can.

## Where the limits are checked

### Environments

`EnvironmentsRepository.create` takes the tenant row `FOR NO KEY UPDATE`, counts,
and returns `EnvironmentCreationResult.LimitReached`.
`EnvironmentService.validateCreate` reads the same count first, so a full tenant
is refused before two root CAs are generated.

### Servers

`ServerService.create` is the one place an environment server is made, so the
check covers the named create and `createForDeployment` both. It takes the
environment row `FOR NO KEY UPDATE` through
`EnvironmentServersRepository.lockAndCountActive`, and the lock is held until
the transaction commits, so two deployments into the same environment cannot
each see a free slot.

`DeploymentService.create` is `@Transactional`, so a refusal rolls the whole
deployment back: no pair, no wireguard identity, no deployment row and no jobs
are left behind. That is why the deployment needs no check of its own.

## The error messages

Both carry `ErrorCodes.LIMIT_REACHED` and an empty field: a full tenant takes no
environment whatever it is called, and a full environment takes no server
whatever type is asked for. The console renders an unbound error above the form.

**Environment:**

```
an organization can have at most 1 environments, delete one before you add another
```

**Server:**

```
environment 'production' can have at most 2 servers, delete one before you deploy another service into it
```

Each wording is written once and used by every path that refuses.

## Limits that are code

Some counts are a fact of the service, not a business rule, so they are constants
and not configuration:

* A `postgresql-standalone` instance holds at most `10` databases,
  `PostgresqlStandaloneServiceConfig.MAX_DATABASES`. Each database is a
  provisioner resource that is rebuilt on every diff tick. The `databases`
  option carries the bound as `maxItems`, so the console stops offering the add
  dialog at the maximum and the api refuses a larger document with
  `ErrorCodes.MAX` on the `databases` field.
* An artifact upload is at most `maxSizeBytes` of its artifact option, and
  at most `512MB` for all uploads (`spring.servlet.multipart` in
  `application.yml`). `ArtifactUploadInterceptor` refuses an upload before
  the controller reads the body:
  * `411` when the request has no `Content-Length`.
  * `413` when the `Content-Length` is more than `maxSizeBytes` plus
    `ArtifactsController.MULTIPART_OVERHEAD_BYTES`.
  * `429` when the tenant sent more than `30` uploads in one hour,
    `ArtifactUploadRateLimiter.DEFAULT_LIMIT`.

  The early refusal works only with `spring.servlet.multipart.resolve-lazily`
  set to `true`. If it is `false`, Spring reads the full body before the
  interceptor. After the body is read, the controller does a check of the
  exact file size again.

## Not covered

* A per-tenant plan. Every tenant of one installation gets the same numbers.
* The environment message says "an organization". The glossary says the word a
  tenant reads is **account**. Changing it is a one-line fix of its own.
