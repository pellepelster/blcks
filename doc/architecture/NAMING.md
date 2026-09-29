# Naming of external resources

This file records the name that blcks gives to each thing it makes outside its own
database. A machine at a provider, a bucket, a domain name, a linux account, a
systemd unit and a terraform resource all get their name from a rule in this file.

Read [STORAGE.md](STORAGE.md) for the paths on a machine, and
[GLOSSARY.md](GLOSSARY.md) for the words.

## The example

All the names below are made from one tenant, one environment and one service.

| Thing                    | Name          | Resource id    |
|--------------------------|---------------|----------------|
| tenant                   | `acme`        | `k3m9qz1a7fv2` |
| environment              | `default`     | `p8x4tw6c2nd5` |
| service (`java-spring`)  | `shop`        | `r7yb1ks9mte4` |
| deployment               | -             | `d2n5vq8hjw3x` |
| server                   | `acme-default-shop-default-0` | `s5f1hd8pzq7r` |

The root domain is `blcks.de` in prod and `blcks-test.de` in dev.

A resource id has 12 characters from `a-z` and `0-9`
(`ModelConstants.newResourceId`). blcks makes it, and a user cannot select it.

A name that a user types must have 3 to 64 characters, and must match
`[a-z][a-z0-9-]*` (`NameValidators.kt`). The model accepts more characters
(`EntityName.VALID_NAME`), because it must keep older rows readable.

## Two families of name

The suffix of the function says which family a name is in.

- `<type>Name` is a name that a person reads. The console, the API and a log line
  show it, and it is made of the names that a tenant gave.
- `<type>ResourceName` is the name of a thing outside blcks: a bucket at AWS, a
  server at hetzner, a linux account on a machine. It is made of resource ids only.
  Thus it holds no name, and it does not change if a name changes.

A resource id is a third thing, and `ModelConstants` does not make one.
`blcks-base/src/main/kotlin/de/solidblocks/base/entities/ResourceIds.kt` gives one
id to each entity, and `ModelConstants` only joins them.

A name at a provider tells a person nothing. Thus each resource at AWS and at
hetzner also carries [labels](#labels), which give the names.

## Where the names are made

`blcks-model/src/main/kotlin/de/solidblocks/cloud/model/ModelConstants.kt` makes
almost all of them. Do not assemble a name at a call site.
`blcks-model/src/test/kotlin/de/solidblocks/cloud/model/ResourceNameTest.kt` holds
each rule below with the name that it renders.

| Function                          | Pattern                              | Example                                              |
|-----------------------------------|--------------------------------------|------------------------------------------------------|
| `environmentResourceName`         | `<tenant rid>-<env rid>`             | `k3m9qz1a7fv2-p8x4tw6c2nd5`                          |
| `serverResourceName`              | `<env resource name>-<server rid>`   | `k3m9qz1a7fv2-p8x4tw6c2nd5-s5f1hd8pzq7r`             |
| `serviceResourceName`             | `<env rid>-<svc rid>`                | `p8x4tw6c2nd5-r7yb1ks9mte4`                          |
| `postgresInstanceResourceName`    | the same, with `_` in place of `-`   | `p8x4tw6c2nd5_r7yb1ks9mte4`                          |
| `serverName`                      | `<tenant>-<env>-<svc>-<role>-<index>`| `acme-default-shop-default-0`                        |
| `serviceDomainName`               | `<svc>.<env>.<tenant>`               | `shop.default.acme`                                  |
| `serviceDomain`                   | the same, with `.<root domain>`      | `shop.default.acme.blcks.de`                         |
| `linkVariableName`                | `BLCKS_<TARGET>_[<SEGMENT>_]<VAR>`   | `BLCKS_SHOP_DB_ORDERS_PASSWORD`                      |
| `resourceGroupName(deployment)`   | `deployment-<rid>`                   | `deployment-d2n5vq8hjw3x`                            |
| `resourceGroupName(environment)`  | `environment-<rid>`                  | `environment-p8x4tw6c2nd5`                           |
| `resourceGroupName(server)`       | `server-<rid>`                       | `server-<server rid>`                                |

A provisioner resource group is a blcks thing, and no provider makes one. Thus
`resourceGroupName` is in neither family.

Three rules control the length and the characters:

- A name at a provider starts with the tenant, because an S3 bucket name is unique
  in all of AWS and not in one account. A name on a machine starts with the
  environment, because it must stay short.
- `serviceResourceName` has two parts of 12 characters and one hyphen. Thus it has
  25 characters, and it stays below the limit of 32 characters for a linux account
  name. The `java_service` role names the account after it.
- `postgresInstanceResourceName` uses `_`, because systemd changes a `-` in the
  instance part of a template unit to a `/`. A `-` thus makes a path below
  `/etc/postgresql` that cannot exist, and the instance does not start.

`serviceDomainName` gives null if one of the three names is not a DNS label. blcks
then deploys the service without a domain name. It stays a name and not a resource
name, although a hetzner DNS record carries it: a tenant selects it and dials it.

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

Every name below the root domain belongs to the platform: the wildcard record of
the zone points all of them at the platform host. A tenant cannot register such a
name as a custom domain (`DomainService` refuses it with `NAME_RESERVED`), and
`CaddyProxyManager` does not route one that is assigned. Without this rule, a tenant
could serve its page under the page host or the service host of another tenant.

## Buckets

**Page bucket**, in the S3 API of blcks (`PagesService.bucket`):

```
<tenant>-<environment>-<page>      acme-default-blog
```

All three names can hold a `-`. Thus `pagesClaimingBucket` tries each `-` as the
separator. blcks refuses a new page if any bucket that it would claim is not free.

**Backup bucket and IAM user** of an environment at AWS
(`EnvironmentService.backupStorageResources`), from `environmentResourceName`:

```
bucket      k3m9qz1a7fv2-p8x4tw6c2nd5
IAM user    k3m9qz1a7fv2-p8x4tw6c2nd5
IAM policy  k3m9qz1a7fv2-p8x4tw6c2nd5   (AwsIamUser.policyName)
```

One writer belongs to one bucket, and one bucket belongs to one environment. Thus
the three have the same name. The policy is an inline policy below its user, and
the pair is unique. Thus the policy needs no suffix, and AWS cannot tag it - the
tags of the user hold for it.

## Machines at a provider

A machine carries two names. `serverName` is the readable one, and the console,
the API and a log line show it. `serverResourceName` is the one that a provider
gets, and it holds resource ids only.

```
hetzner server    k3m9qz1a7fv2-p8x4tw6c2nd5-s5f1hd8pzq7r
hetzner ssh key   the same name
hetzner volume    the same name
hetzner network   k3m9qz1a7fv2-p8x4tw6c2nd5   (environmentResourceName)
hetzner subnet    10.0.1.0/24                 (PrivateNetwork.SUBNET)
hetzner firewall  p8x4tw6c2nd5-r7yb1ks9mte4   (serviceResourceName)

libvirt domain    k3m9qz1a7fv2-p8x4tw6c2nd5-s5f1hd8pzq7r
```

The ssh key and the volume of a machine take the name of the machine. Hetzner
installs a key only at the creation of a server, and each machine has one volume.

A `java-spring` service with a public port gets one firewall in each environment.
The firewall has the name of the service in that environment, not the name of the
deployment. Thus a redeploy uses the same firewall. The firewall attaches by the
label selector `ResourceLabels.serviceSelector`: the environment resource id and
the service resource id.

The subnet has no name of its own. Hetzner addresses a subnet by its range, thus
the range is the name. One network and one subnet belong to one environment, and
each machine of that environment holds one address in the subnet, from `10.0.1.1`
up. `PrivateNetwork` in `blcks-model` gives the network, the subnet and each
address. The first address of the network, `10.0.0.1`, is the gateway of hetzner,
and the subnet starts above it - thus no address in the subnet is reserved.

blcks gives the address when it makes the server, and the machine keeps it. A
destroyed server gives its address back. A libvirt domain gets no address of ours:
it uses the network of its host.

`LibvirtWrapper` makes each other name on the host from the domain name:

```
overlay disk       <name>.qcow2
data disk          <name>-data.qcow2
cloud-init seed    <name>-seed.iso
instance-id        <name>
local-hostname     <name>
```

A provider makes this name the host name of the machine. The name has 38
characters and is a DNS label, thus a host name can hold it.

## Labels

Each resource at AWS and at hetzner carries labels. AWS says tag and hetzner says
label; the thing is the same, and both take the map that
`blcks-model/src/main/kotlin/de/solidblocks/cloud/model/ResourceLabels.kt` renders.
`ResourceLabelKeys` in `blcks-api` holds the keys.

The name of a resource gives no name of an entity. The labels give them, each as
the name that a person reads and as the resource id that blcks addresses it by.

| Key                                | Value             |
|------------------------------------|-------------------|
| `blcks.de/tenant-name`             | `acme`            |
| `blcks.de/tenant-resource-id`      | `k3m9qz1a7fv2`    |
| `blcks.de/environment-name`        | `default`         |
| `blcks.de/environment-resource-id` | `p8x4tw6c2nd5`    |
| `blcks.de/service-name`            | `shop`            |
| `blcks.de/service-resource-id`     | `r7yb1ks9mte4`    |
| `blcks.de/deployment-resource-id`  | `d2n5vq8hjw3x`    |

The keys that a resource carries follow the thing that makes it:

| Resource                        | Made in                              | Keys                        |
|---------------------------------|--------------------------------------|-----------------------------|
| AWS bucket, AWS IAM user        | `EnvironmentService`                 | tenant, environment         |
| hetzner network                 | `HetznerNetworkResourcesFactory`     | tenant, environment         |
| hetzner subnet                  | `HetznerNetworkResourcesFactory`     | none - a subnet takes no labels |
| hetzner server, ssh key, volume | `ServerService`                      | tenant, environment, service|
| hetzner DNS record              | `JavaSpringService`                  | tenant, environment, service, deployment |
| hetzner firewall of a service   | `JavaSpringService`                  | tenant, environment, service|

A machine gets no deployment key. A placement slot lives longer than a rollout.
Thus a deployment id on a machine becomes old, and each rollout would report a
change.

A machine that fills no slot of a service - one that a tenant made outside a
deployment - carries the keys of its environment only.

A label value has a maximum of 63 characters and must not end with `-`, `.` or
`_`. This is the hetzner limit, and it is lower than the AWS limit. A name in the
model can have 255 characters. Thus `ResourceLabelKeys.labelValue` cuts a value.
Two resources with the same cut value still have different names.

A resource that gives no labels keeps the labels that it has. Thus a test that
labels a bucket itself does not lose its labels to an apply.

The two labels `blcks.de/ssh-keys` and `blcks.de/user-data` are different. The
hetzner provisioner writes them for itself, to record what a server was made with.

The libvirt provisioner has no labels. A libvirt domain thus carries the names in
neither its name nor a label.

## Paths

[STORAGE.md](STORAGE.md) gives the full layout. These are the paths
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

**`java_service`** uses `serviceResourceName` as `java_service_id` for all of these:

```
linux user and group   p8x4tw6c2nd5-r7yb1ks9mte4
directory              /opt/<id>
configuration          /opt/<id>/config/application.properties
environment file       /opt/<id>/config/environment
systemd unit           /etc/systemd/system/<id>.service
caddy site             /etc/caddy/conf.d/<id>.caddy
```

The environment file holds the variables that the tenant set for the service, the
variables that links hand over (`BLCKS_…`), and `JAVA_TOOL_OPTIONS` when the JVM
metrics are on.

**`postgres_standalone`** uses `postgresInstanceResourceName` as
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
command                /usr/local/sbin/restic-<name>
systemd unit and timer restic-<name>.service, restic-<name>.timer
repository path        <bucket>/restic/<name>/<sha256(password)[:16]>
```

**`docker_quadlet`** writes `/etc/containers/systemd/<container>.container` and
`/etc/containers/systemd/<network>.network`. A deployed environment uses the
network `blcks` and the containers `keycloak`, `controller` and `caddy`.

**`vector_controller`** installs Vector from its package on the controller host.
The unit is `vector.service`, with the drop-in
`/etc/systemd/system/vector.service.d/account.conf`.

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
        firewalls      blcks-dev-controller, blcks-dev-logs,
                       blcks-dev-tenant-servers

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
