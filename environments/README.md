# environments

What the platform runs on. Three of them:

- **`local`** - the development stack on this machine: postgres, keycloak, caddy,
  mailpit and VictoriaLogs as containers (`mise env:local:clean-start`), with the
  controller and frontend run from the IDE or `mise dev:backend:run`. The log store
  is behind vmauth on `:9428` like a deployed one, because that is what files a
  machine's records under its tenant; the store itself is on `127.0.0.1:9430`, which
  is the vmui and the only way to read a tenant that is not your own.
- **`dev`** and **`prod`** - a controller and a logs server at Hetzner, described by
  the shared [`modules/blcks-env-instance`](modules/blcks-env-instance) terraform module and
  provisioned by [`modules/ansible/site.yml`](modules/ansible/site.yml) with the
  roles from the [`blcks.cloud`](../blcks-ansible/ansible_collections/blcks/cloud)
  collection.

Each deployed environment is more than one terraform stack, each with its own state:

- **`base`** - what outlives a rebuild, described by
  [`modules/blcks-env-base`](modules/blcks-env-base): the mail domain, the backup bucket, the
  ECR repositories, the AWS users the server reaches them with, and every generated
  secret of the environment - the database and keycloak passwords, the controller's
  admin token, the two backup repository passwords and the log store's accounts and
  signing key. `prod` still keeps its servers here too.
- **`instance`** (`dev` only) - the servers, volumes, network and DNS records,
  described by [`modules/blcks-env-instance`](modules/blcks-env-instance). Destroy and apply it as often
  as necessary, the mail domain, backups, images and secrets in `base` stay in place.
  It generates nothing but the machines' own ssh identity; the secrets reach it from
  `base` and it only writes them into the ansible inventory.
- **`config`** - the keycloak realm, applied after the playbook. It reads the other
  stacks' outputs through their remote state.

## Creating an environment

```sh
mise env:dev:create     # terraform apply, then the ansible playbook
```

The steps also run separately - `mise env:dev:tf:base apply`,
`mise env:dev:tf:instance apply` and `mise env:dev:ansible:run` - which is what to do
when only the servers or only the provisioning changed. All are idempotent: creating
an environment that exists changes only what drifted.

**Beforehand:**

- **Credentials in `pass`**, which the mise tasks read: the hcloud api token
  (`hetzner/blcks/<env>/hcloud_api_token`), the AWS keys for the terraform state
  bucket and the ECR repositories (`aws/pelle/blcks-<env>/admin/*`), and the Scaleway
  keys the mail module uses.
- **The terraform state bucket** (`blcks-<env>-terraform-state`) and, on a fresh
  checkout, `mise env:dev:tf:base:init` and `mise env:dev:tf:instance:init`.
- **The DNS zone** the environment names (`blcks-test.de` for dev) hosted at Hetzner
  DNS. Terraform writes `@`, `*`, `logs` and `logs.internal` into it.

**Terraform leaves behind** `output/environments/<env>/`: the ssh config, key and
pinned known_hosts the `env:<env>:*:ssh` tasks use, and the ansible inventory the
playbook reads. Regenerated on every apply, so a rebuilt environment brings new
addresses along with the files naming them.

**After the playbook:**

- **The providers and server types are seeded**, by `mise env:dev:seed`: the aws and
  hetzner-cloud providers and the two Hetzner server types. It leaves alone whatever is
  already there, so it is safe to run after every rebuild - a controller that restored
  its database usually has them. It registers no tenant, because a console that faces
  the internet is where a tenant registers itself, and no libvirt provider, because that
  hypervisor is the developer's machine. `mise dev:seed` is the counterpart for the
  local stack, and seeds both of those as well.
- **The controller admin token** is what the admin cli authenticates with; it is the
  `controller_admin_token` output of the `base` stack, and `mise env:dev:admin-cli`
  points the cli at the environment with it.
- **The controller and keycloak images must exist** in the environment's ECR
  repositories, or their containers cannot start.
- **Caddy needs DNS to have propagated** before it can answer the certificate
  authority's http challenge - on the controller for the tenant domains, on the logs
  server for `logs.<zone>`. It retries on its own; restarting the unit forces it.

## Reaching a deployed environment

```sh
mise env:dev:controller:ssh          # a shell on the controller
mise env:dev:logs:ssh                # a shell on the logs server
mise env:dev:logs:ui                 # tunnel the log store's ui to :9429
mise env:dev:keycloak:tunnel         # tunnel keycloak's admin console to :18081
```

The log store answers on `https://logs.<zone>:9428` through vmauth, which is
authenticated; `:9429` on the host is the same store without vmauth, which is why it
is only ever reached through that tunnel. What the accounts may do is in the
[`victorialogs`](../blcks-ansible/ansible_collections/blcks/cloud/roles/victorialogs/README.md)
role.

Keycloak's admin console and admin api are reached the same way, and for the same
reason. `idp.<zone>` serves the realm the platform logs in through, and caddy answers
`403` there for `/admin` and `/realms/master` - the console, the admin api and the
realm the admin account lives in. Whoever holds that password would otherwise
administer every realm from anywhere. The container publishes those paths on the
controller's loopback only, so the tunnel is the way in: open it and the console is at
`http://localhost:18081/admin/`.

The config stack manages the realm through the same tunnel, which
`mise env:<env>:tf:config:*` opens by itself for the length of the terraform run - so
`mise env:dev:provision` needs no tunnel started by hand. Keycloak keeps issuing its
tokens under the public hostname and accepts them on the loopback address, because the
admin api is a backchannel caller.

## Static files

The repository's [`static/`](../static) directory is served at `static.<zone>`. The
playbook copies it to `/storage/volume/data/static` with the
[`blcks_static`](modules/ansible/blcks_static/README.md) role, and caddy reads it from
there - the controller builds the route from `solidblocks.static-dir`, whose default is
that same path. Put a new file there and run `mise env:dev:ansible:run`.

Only files are served: caddy answers no index document and lists no directory, so a
request must name a file. Each run makes the directory on the machine the same as
`static/`, so a file deleted from `static/` stops being served after the next
`mise env:dev:ansible:run`. Keep nothing but the static files in that directory,
because the playbook deletes all other content.

`static/cli/` holds the CLI binaries the console's CLI page links to. They are build
output, not tracked content: `mise dev:cli:build` writes them, and both
`mise env:dev:ansible:run` and `mise env:prod:ansible:run` run that task first, so the
playbook never installs a static directory that has no binaries in it.

## Secret keys

The controller encrypts the rows of its `secrets` table. These rows hold the cloud
credentials, the SSH and CA private keys and the database passwords. Each row records
the secret key version that encrypted it.

The playbook gives the controller one variable for each key version:

| Variable | Value |
| -------------------------- | -------------------------------------------------------- |
| `SOLIDBLOCKS_SECRETKEYS_1` | `insecure-default-secret-key`, the public default key |
| `SOLIDBLOCKS_SECRETKEYS_2` | the `controller_secret_key` output of the `base` stack |

The highest version encrypts. At startup, the controller encrypts again each row with a
lower version. The log then shows `rotated <n> secrets to key version <version>`.

Version 1 is the public key that encrypted all rows before issue #288. Keep it while a
database backup from before the change to version 2 exists. pgBackRest keeps twelve
monthly backups, so remove version 1 one year after the change at the earliest. A
restore of such a backup without version 1 makes all its secrets unreadable.

The controller does not start when the highest key is the public default key. Only the
`local`, `test` and `openapi` profiles permit it. `SOLIDBLOCKS_PROD=false` also permits
it; do not set this variable on a deployed environment.

**To add a key:**

1. Add a new `random_password` to `modules/blcks-env-base/secrets.tf`, and pass it through
   the stacks as the existing key is.
2. Add it in `modules/ansible/site.yml` as the next `SOLIDBLOCKS_SECRETKEYS_<version>`.
   Keep all older versions.
3. Apply the `base` and `instance` stacks, then run the playbook.
4. Make sure that the controller log shows the `rotated` line and no
   `failed to rotate secret` line.

Do not change the value of an existing version. The rows and backups that use it then
become unreadable.
`static/java-spring-wuphf.zip` holds the archive of the java-spring example in
[`contrib/examples/java-spring-wuphf`](../contrib/examples/java-spring-wuphf), served at
`static.<zone>/java-spring-wuphf.zip`. A person uploads it to a java-spring service to
try one. It is build output too: `mise dev:examples:build` writes it, and the same two
playbook tasks run that task first.

## Backups

Everything an environment cannot rebuild from this repository is backed up into
`blcks-<env>-backup`, the bucket the `base` stack owns. Two mechanisms write into it,
each with its own repository layout:

| What | How | Where in the bucket |
| ------------------------------- | ------------------------------------ | --------------------------------- |
| the controller's own database   | pgBackRest, full at 02:00 UTC        | `pgbackrest/<instance>/<version>` |
| caddy's certificates and config | restic, job `caddy`, hourly at `:00` | `restic/caddy/<hash>`             |
| what the tenants published      | restic, job `tenants`, hourly at `:20` | `restic/tenants/<hash>`         |
| the log store                   | restic, job `victorialogs`, hourly at `:00` | `restic/victorialogs/<hash>` |

The restic repositories are encrypted, so the bucket only ever holds ciphertext; the
password is terraform's and is kept in its state. `<hash>` is the first sixteen
characters of its sha256, which is what makes a rotated password start a fresh
repository instead of failing against the old one.

The three run every hour, so an hour is what a failure costs. Retention is applied after
a backup that succeeded and keeps twenty-four hourly, seven daily, four weekly and
twelve monthly snapshots: the last day hour by hour, and the days before it thinned to
what those counts name. The two of the controller are twenty minutes apart, so they
never read the volume and write the bucket together.

What is deliberately **not** backed up: `data/static`, which the playbook rewrites from
this repository's [`static/`](../static) on every run, and `data/vector`, which holds
the log shipper's read offsets - restoring a stale offset onto a rebuilt machine makes
it ship a file twice or skip part of one.

A machine that is rebuilt restores itself: the
[`restic_backup`](../blcks-ansible/ansible_collections/blcks/cloud/roles/restic_backup/README.md)
role restores a backup path that holds nothing before it installs the timer, and it
stands before the store and the containers in the playbook for that reason. A path that
holds anything is left as it is, so restoring over live data is a hand operation:

```sh
mise env:dev:controller:ssh
restic-tenants snapshots                       # what there is
restic-tenants restore latest --target /       # over the live path
```

Every job installs `/usr/local/sbin/restic-<name>`, which runs restic against that job's
repository with its password and keys, and takes the job's lock so a restore and a
backup never run together.

## Destroying one

```sh
mise env:dev:tf:instance:destroy     # the servers and volumes
mise env:dev:tf:base:destroy         # the mail domain, backup bucket and image repositories
```

Nothing outside terraform's state is removed: the ECR images, the S3 backup bucket's
contents and whatever the log store still holds outlive it. `env:dev:tf:instance:taint`
and `env:dev:tf:instance:destroy:server` replace or remove only the controller, and
keep its volume.
