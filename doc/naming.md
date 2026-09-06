# Naming of external resources

This file records the name that blcks gives to each thing it makes outside its own
database. A machine at a provider, a bucket, a domain name, a linux account, a
systemd unit and a terraform resource all get their name from a rule in this file.

Read [STORAGE.md](architecture/STORAGE.md) for the paths on a machine, and
[GLOSSARY.md](GLOSSARY.md) for the words.

## The example

All the names below are made from one tenant, one environment and one service.

| Thing                    | Name          | Resource id    |
|--------------------------|---------------|----------------|
| tenant                   | `acme`        | `k3m9qz1a7fv2` |
| environment              | `default`     | `p8x4tw6c2nd5` |
| service (`java-spring`)  | `shop`        | `r7yb1ks9mte4` |
| deployment               | -             | `d2n5vq8hjw3x` |

The root domain is `blcks.de` in prod and `blcks-test.de` in dev.

A resource id has 12 characters from `a-z` and `0-9`
(`ModelConstants.newResourceId`). blcks makes it, and a user cannot select it.

A name that a user types must have 3 to 64 characters, and must match
`[a-z][a-z0-9-]*` (`NameValidators.kt`). The model accepts more characters
(`EntityName.VALID_NAME`), because it must keep older rows readable.

## Where the names are made

`blcks-model/src/main/kotlin/de/solidblocks/cloud/model/ModelConstants.kt` makes
almost all of them. Do not assemble a name at a call site.

| Function                          | Pattern                              | Example                                              |
|-----------------------------------|--------------------------------------|------------------------------------------------------|
| `environmentResourceId`           | `<tenant rid>-<env rid>`             | `k3m9qz1a7fv2-p8x4tw6c2nd5`                          |
| `deploymentResourceId`            | `deployment-<env id>-<depl rid>`     | `deployment-k3m9qz1a7fv2-p8x4tw6c2nd5-d2n5vq8hjw3x`  |
| `serviceResourceId`               | `<env rid>-<svc rid>`                | `p8x4tw6c2nd5-r7yb1ks9mte4`                          |
| `postgresInstanceId`              | the same, with `_` in place of `-`   | `p8x4tw6c2nd5_r7yb1ks9mte4`                          |
| `serverName`                      | `<tenant>-<env>-<svc>-<role>-<index>`| `acme-default-shop-default-0`                        |
| `networkName`                     | `<tenant>-<env>`                     | `acme-default`                                       |
| `bucketName`                      | `<tenant>-<env>`                     | `acme-default`                                       |
| `resourceGroupName(deployment)`   | `deployment-<rid>`                   | `deployment-d2n5vq8hjw3x`                            |
| `resourceGroupName(environment)`  | `environment-<rid>`                  | `environment-p8x4tw6c2nd5`                           |
| `resourceGroupName(server)`       | `server-<rid>`                       | `server-<server rid>`                                |
| `serviceDomainName`               | `<svc>.<env>.<tenant>`               | `shop.default.acme`                                  |
| `serviceDomain`                   | the same, with `.<root domain>`      | `shop.default.acme.blcks.de`                         |
| `linkVariableName`                | `BLCKS_<TARGET>_[<SEGMENT>_]<VAR>`   | `BLCKS_SHOP_DB_ORDERS_PASSWORD`                      |

Two rules control the length and the characters:

- `serviceResourceId` has two parts of 12 characters and one hyphen. Thus it has
  25 characters, and it stays below the limit of 32 characters for a linux account
  name. The `java_service` role names the account after it.
- `postgresInstanceId` uses `_`, because systemd changes a `-` in the instance part
  of a template unit to a `/`. A `-` thus makes a path below `/etc/postgresql`
  that cannot exist, and the instance does not start.

`serviceDomainName` gives null if one of the three names is not a DNS label. blcks
then deploys the service without a domain name.

## Host names

`CaddyProxyManager` makes these names from the root domain.

| Host                        | Is                             |
|-----------------------------|--------------------------------|
| `api.blcks.de`              | the API                        |
| `console.blcks.de`          | the console                    |
| `s3.blcks.de`               | the S3 API                     |
| `idp.blcks.de`              | Keycloak                       |
| `static.blcks.de`           | the static files of blcks      |
| `blog.acme.blcks.de`        | a page: `<page>.<tenant>.<root domain>` |
| `shop.default.acme.blcks.de`| a `java-spring` service        |

The ACME contact address is `info@blcks.de`.

The host of a page does not name the environment, but the bucket of the same page
does. The domains that are assigned to an environment serve the content of that
environment.

## Buckets

**Page bucket**, in the S3 API of blcks (`PagesService.bucket`):

```
<tenant>-<environment>-<page>      acme-default-blog
```

All three names can hold a `-`. Thus `pagesClaimingBucket` tries each `-` as the
separator. blcks refuses a new page if any bucket that it would claim is not free.

**Backup bucket and IAM user** of an environment at AWS
(`EnvironmentService.backupStorageResources`):

```
bucket      acme-default
IAM user    acme-default
IAM policy  acme-default-policy       (AwsIamUser.policyName)
```

One writer belongs to one bucket. Thus the two have the same name.

## Paths

[STORAGE.md](architecture/STORAGE.md) gives the full layout. These are the paths
that hold a name:

```
platform data      /storage/volume/data/{caddy,postgresql,static,victorialogs,vector}
deployment data    /storage/local/data/tenants/k3m9qz1a7fv2/environments/p8x4tw6c2nd5/services/r7yb1ks9mte4/postgresql
deployment backup  /storage/local/backup/tenants/.../services/r7yb1ks9mte4/pgbackrest
page content       /storage/volume/data/tenants/.../services/r7yb1ks9mte4/s3/data
pgBackRest repo    /tenants/.../services/r7yb1ks9mte4/pgbackrest/18
artifact           tenants/<t>/services/<s>/artifacts/<type>/<generation>/<filename>
takeout            tenants/<t>/takeouts/<uuid>.zip
```

The page content directory has two adjacent directories, `meta` and `uploads`. The
web server serves neither.

The pgBackRest repository is a path in the bucket of the environment. The last
segment that blcks gives is the major version. The role adds one more segment
below it: the digest of the passphrase.

A user downloads a takeout with the name
`takeout-<service>-<takeout rid>.zip`, for example `takeout-shop-d2n5vq8hjw3x.zip`.

## Names on a machine

**`java_service`** uses `serviceResourceId` as `java_service_id` for all of these:

```
linux user and group   p8x4tw6c2nd5-r7yb1ks9mte4
directory              /opt/<id>
configuration          /opt/<id>/config/application.properties
environment file       /opt/<id>/config/environment
systemd unit           /etc/systemd/system/<id>.service
caddy site             /etc/caddy/conf.d/<id>.caddy
```

**`postgres_standalone`** uses `postgresInstanceId` as
`postgres_standalone_instance_id`:

```
cluster                /etc/postgresql/18/<instance>/
systemd unit           postgresql@18-<instance>.service
data directory         <base>/<instance>/18
pgBackRest stanza      <instance>
pgBackRest config      /etc/pgbackrest/conf.d/<instance>.conf
backup timers          pgbackrest-<instance>-full.timer
                       pgbackrest-<instance>-incr.timer
```

**`restic_backup`** uses `restic_backup_name`:

```
environment file       /etc/restic/<name>.env
systemd unit and timer restic-<name>.service, restic-<name>.timer
```

**`docker_quadlet`** writes `/etc/containers/systemd/<container>.container` and
`/etc/containers/systemd/<network>.network`. A deployed environment uses the
network `blcks` and the containers `keycloak`, `controller`, `caddy` and `vector`.

## PostgreSQL databases and roles

The tenant gives the name of each database and each user. blcks adds two names:

- The owner role of a database has the name of the database.
- The admin user of a database is `<database>_admin`
  (`PostgresqlStandaloneServiceConfig.ADMIN_USER_SUFFIX`).

The superuser is `rds`, and the instance listens on port 5432. blcks refuses a
configuration in which a user has the name of a database, the name of an admin
user, or the name `rds`.

## Keycloak

| Thing                | Name                                |
|----------------------|-------------------------------------|
| realm                | `blcks`                             |
| console client       | `blcks-frontend`                    |
| CLI client           | `blcks-cli`                         |
| group of a tenant    | the name of the tenant, e.g. `acme` |
| user                 | the login name of the user          |

## Log store

VictoriaLogs uses numbers, not names. A record belongs to the pair
`(AccountID, ProjectID)`. blcks fills the pair with the `logsAccountId` of the
tenant and the `logsProjectId` of the environment. The pair `(0, 0)` belongs to
the platform, and no tenant gets it.

The metric store has no tenants. Each series of a tenant thus carries the label
`tenant_resource_id=k3m9qz1a7fv2`.

## Terraform for a platform environment

The modules below `environments/` make the machines of the platform itself. Each
name starts with `blcks-<environment>`, and the environment is `dev` or `prod`.

```
hcloud  network        blcks-dev
        ssh key        blcks-dev-controller
        servers        blcks-dev-controller, blcks-dev-logs
        volumes        blcks-dev-controller-data, blcks-dev-logs-data
        primary IPs    blcks-dev-controller-ipv4, blcks-dev-controller-ipv6
                       blcks-dev-logs-ipv4, blcks-dev-logs-ipv6
        firewalls      blcks-dev-controller, blcks-dev-logs

aws     bucket         blcks-dev-backup
        IAM users      blcks-dev-backup, blcks-dev-server
        IAM policies   blcks-dev-backup, blcks-dev-server
        ECR            blcks-dev/keycloak, blcks-dev/controller
        state bucket   blcks-dev-terraform-state
        state keys     environments/dev/terraform.tfstate
                       environments/dev/config/terraform.tfstate

dns     @ and *        A and AAAA, to the controller
        logs           A, the public address of the log store
        logs.internal  A, the private address of the log store

mail    domain         mail.blcks-test.de, with its DKIM and SPF records
```

The records `logs.internal` make the node `internal.<zone>`. The wildcard does not
answer below that node. Thus a tenant cannot have the name `internal`.

## Known risks

- The backup bucket of an environment is `<tenant>-<environment>`, and it has no
  prefix for the installation. An S3 bucket name is unique in all of AWS. Two
  installations with a tenant of the same name thus want the same bucket, and the
  second installation does not get it. `ModelConstants.bucketName` records this.
- Two comments give an older form of the page bucket name, with two parts:
  `PageBucketAccessCallback.kt` and `PageBucketPathResolver.kt`. The code makes a
  name with three parts.
