# Resource limits

Two counts are **configuration** instead of code: how many **environments** one
**tenant** may hold, and how many **servers** one environment may hold. The
operator sets both for the whole installation. There is no per-tenant plan, and
this change does not add one.

The environment count existed before as the constant
`MAX_ENVIRONMENTS_PER_TENANT = 3`. The server count did not exist at all: an
environment took as many servers as the tenant deployed services into it.

The words are the ones in the [glossary](GLOSSARY.md): *tenant*, *environment*,
*server*, *service*, *deployment*.

## Why

The environment limit is a business rule, not a fact of the code. An operator
who runs a private installation, or a test environment, had no way to change it
short of a rebuild. It belongs beside the other numbers an operator sets, such
as the registration rate limits.

The server limit did not exist. Every server is a billed machine at a provider.
Nothing stopped one tenant from deploying services until an account was
exhausted. The limit gives the operator a ceiling.

Both are global. A per-tenant plan is a larger feature: it needs a column, an
admin endpoint and a console view. This change keeps one number for every
tenant, which is what the code already assumed.

## The configuration

`SolidblocksLimitsConfiguration` in `blcks-env-base`, bound to the prefix
`solidblocks.limits`.

| Property | Default | Environment variable |
|---|---|---|
| `solidblocks.limits.environments-per-tenant` | `1` | `BLCKS_MAX_ENVIRONMENTS_PER_TENANT` |
| `solidblocks.limits.servers-per-environment` | `2` | `BLCKS_MAX_SERVERS_PER_ENVIRONMENT` |

The defaults are the production numbers. A tenant keeps the environment it
registered with and adds none, and each environment runs at most two
server-backed services.

Both values must be at least `1`. A value of `0` would be an installation no
tenant can register with, which is a misconfiguration rather than a setting. The
class refuses it at startup, the way `SolidblocksBaseConfiguration` refuses a
blank root domain.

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

**Environments**: the ones that are not deleted, which is the rule that was
already there. A deleted environment holds no bucket, no network and no jobs, so
it takes no slot.

**Servers**: the environment servers whose `deleted` is null. A server whose
deletion was asked for but is not finished still holds a machine, so it counts.
The same rule the server jobs use.

Both counts read with admin permissions. A slot is taken by a resource the
caller cannot see just as much as by one it can.

## Where the limits are checked

### Environments

Unchanged apart from where the number comes from.
`EnvironmentsRepository.create` takes the tenant row `FOR NO KEY UPDATE`, counts,
and returns `EnvironmentCreationResult.LimitReached`. That is the decision.
`EnvironmentService.validateCreate` reads the same count first, so a full tenant
is refused before two root CAs are generated.

### Servers

`ServerService.create(environment, name, serverType, permissions)` is the one
place an environment server is made. Both the named create and
`createForDeployment` go through it, so the check sits there and covers both.

Before the row it takes the environment row `FOR NO KEY UPDATE` through
`EnvironmentServersRepository.lockAndCountActive(environment)`, and throws
`ValidationErrorsException` when the count has reached the limit. The lock is
held until the transaction commits, so two deployments into the same environment
cannot each see a free slot.

`DeploymentService.create` is `@Transactional`, so a refusal from the server
create rolls the whole deployment back. No pair, no wireguard identity, no
deployment row and no jobs are left behind. This is the same shape the
environment create already has, and the reason the deployment needs no check of
its own.

## The error messages

Both carry `ErrorCodes.LIMIT_REACHED` and an empty field. The limit names no
field: a full tenant takes no environment whatever it is called, and a full
environment takes no server whatever type is asked for. The console renders an
unbound error above the form.

**Environment, unchanged apart from the number:**

```
an organization can have at most 1 environments, delete one before you add another
```

**Server:**

```
environment 'production' can have at most 2 servers, delete one before you deploy another service into it
```

Each wording is written once and used by every path that refuses, the way
`EnvironmentService.limitReached` already was.

## Tests

* `SolidblocksLimitsConfigurationTest`: the defaults are the production numbers,
  and a value below `1` is refused.
* `ConfigurationBindingTest`: both bind from the variable names `site.yml`
  passes, so a mistyped prefix cannot leave a production installation on
  defaults that look right.
* `ServerLimitTest`: the create past the limit is refused with the message
  above, a slot is free only once the server is deleted rather than when its
  destroy is asked for, and the count is per environment.
* `DeploymentServerLimitTest`: a deployment into a full environment is refused
  and leaves no server, no deployment and no pair behind.
* `EnvironmentServiceTest`, `EnvironmentsControllerTest`,
  `EnvironmentsRepositoryTest`: unchanged in what they assert, now counting in
  the configured number rather than the deleted constant.

## Not part of this change

* A per-tenant plan. Every tenant of one installation gets the same numbers.
* The environment message says "an organization". The glossary says the word a
  tenant reads is **account**. Changing it is a one-line fix of its own.
