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
  ECR repositories and the AWS users the server reaches them with. `prod` still keeps
  its servers here too.
- **`instance`** (`dev` only) - the servers, volumes, network and DNS records,
  described by [`modules/blcks-env-instance`](modules/blcks-env-instance). Destroy and apply it as often
  as necessary, the mail domain, backups and images in `base` stay in place.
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

- **The database is empty.** A rebuilt environment has no tenant, providers or server
  types; `mise dev:seed` seeds the *local* stack, so seeding a deployed one means the
  admin cli with `BLCKS_API_URL` and `BLCKS_TOKEN` (the `controller_admin_token`
  output) pointed at it.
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

## Destroying one

```sh
mise env:dev:tf:instance:destroy     # the servers and volumes
mise env:dev:tf:base:destroy         # the mail domain, backup bucket and image repositories
```

Nothing outside terraform's state is removed: the ECR images, the S3 backup bucket's
contents and whatever the log store still holds outlive it. `env:dev:tf:instance:taint`
and `env:dev:tf:instance:destroy:server` replace or remove only the controller, and
keep its volume.
