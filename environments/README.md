# environments

What the platform runs on. Three of them:

- **`local`** - the development stack on this machine: postgres, keycloak, caddy,
  mailpit and VictoriaLogs as containers (`mise env:local:clean-start`), with the
  controller and the frontend run from the IDE or `mise dev:backend:run`.
- **`dev`** and **`prod`** - a controller and a logs server at Hetzner, described by
  the shared [`modules/blcks-env`](modules/blcks-env) terraform module and
  provisioned by [`modules/ansible/site.yml`](modules/ansible/site.yml) with the
  roles from the [`blcks.cloud`](../blcks-ansible/ansible_collections/blcks/cloud)
  collection.

## Creating an environment

```sh
mise env:dev:create     # terraform apply, then the ansible playbook
```

It is two steps and can be run separately - `mise env:dev:tf:base apply` and
`mise env:dev:ansible:run` - which is what to do when only the provisioning
changed. Both are idempotent: creating an environment that exists changes only
what drifted.

### What it needs beforehand

- **Credentials in `pass`**, which the mise tasks read: the hcloud api token
  (`hetzner/blcks/<env>/hcloud_api_token`), the AWS keys for the terraform state
  bucket and the ECR repositories (`aws/pelle/blcks-<env>/admin/*`), and the
  Scaleway keys the mail module uses.
- **The terraform state bucket** (`blcks-<env>-terraform-state`) and, on a fresh
  checkout, `mise env:dev:tf:base:init`.
- **The DNS zone** the environment names (`blcks-test.de` for dev) hosted at
  Hetzner DNS. Terraform writes `@`, `*`, `logs` and `logs.internal` into it.

### What terraform leaves behind

`output/environments/<env>/` - the ssh config, key and pinned known_hosts the
`env:<env>:*:ssh` tasks use, and the ansible inventory the playbook reads. It is
regenerated on every apply, so a rebuilt environment brings new addresses along
with the files that name them.

### After the playbook

- **The database is empty.** A rebuilt environment has no tenant, no providers and
  no server types; `mise dev:seed` seeds the *local* stack, so seeding a deployed
  one means the admin cli with `BLCKS_API_URL` and `BLCKS_TOKEN` (the
  `controller_admin_token` output) pointed at it.
- **The controller and keycloak images have to exist** in the environment's ECR
  repositories, or their containers cannot start.
- **Caddy needs DNS to have propagated** before it can answer the certificate
  authority's http challenge - on the controller for the tenant domains, on the
  logs server for `logs.<zone>`. It retries on its own; a restart of the unit
  forces it.

## Reaching a deployed environment

```sh
mise env:dev:controller:ssh          # a shell on the controller
mise env:dev:logs:ssh                # a shell on the logs server
mise env:dev:logs:ui                 # tunnel the log store's ui to :9429
```

The log store answers on `https://logs.<zone>:9428` through vmauth, which is
authenticated; `:9429` on the host itself is the same store without vmauth, which
is why it is only ever reached through that tunnel. See the
[`victorialogs`](../blcks-ansible/ansible_collections/blcks/cloud/roles/victorialogs/README.md)
role for what the accounts may do.

## Destroying one

```sh
mise env:dev:tf:base destroy
```

Nothing outside terraform's state is removed: the ECR images, the S3 backup
bucket's contents and whatever the log store still holds outlive it.
