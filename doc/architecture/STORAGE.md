# Storage layout

Every byte a machine keeps on disk lives at a path this layout derives. A path is
never assembled at a call site, and never built from anything a human can change.
Every segment is a resource id, in the wrapper type its
[entity](CODE.md#entity-types) is carried in.

## Roots

A machine has at most two storage types, mounted at `/storage/<type>`. Nothing is
stored at `/storage` itself.

| Type     | Is                                                       |
| -------- | -------------------------------------------------------- |
| `local`  | attached to the machine; lives and dies with it           |
| `volume` | attached over the network; survives, and can be moved     |

Each carries exactly two roots:

```
/storage/<type>/data      live data - what a service reads and writes while it runs
/storage/<type>/backup    backup repositories - what a restore reads
```

They never overlap, so no single wrong segment points a restore at live data. Both
carry the same structure underneath: a repository's path is its data's path with
the root swapped. A repository is a backup whatever it belongs to - pgBackRest,
restic and the volume snapshot all live below `backup`.

## Paths

```
/storage/<type>/data/<data type>                                     platform's own
/storage/<type>/data/tenants/<t>                                     a tenant's
/storage/<type>/data/tenants/<t>/services/<s>/<data type>            a service's own files
/storage/<type>/data/tenants/<t>/environments/<e>/services/<s>/<dt>  a deployment's, on a machine

/storage/volume/data/caddy          e.g. the ingress caddy's certificates, config and logs
/storage/volume/data/postgresql     e.g. the controller's own database
/storage/volume/data/static         e.g. the files served at static.<root domain>
```

Each owning entity contributes two segments: the plural of its kind (`tenants`,
`services`, `environments`, `deployments`, `servers`) then its **own** resource id,
outermost first. Never a composite - `environmentResourceId` renders
`<tenant>-<environment>` for the provider account, but a path segment uses the bare
id, or two spellings of one path would exist.

Which entities appear follows from the context, not from preference:

- **On a machine** the data belongs to a deployment, which names an environment and
  a service, so both appear.
- **In the blob store** a service's own files belong to it across every deployment,
  and no environment appears. A service is not scoped to an environment - it is
  owned by a resource group under a tenant, and an environment reaches it only
  through a deployment.
- **A page's published files are the exception**: a page holds different content in
  each environment, and the domains assigned to an environment serve that content,
  so the environment appears. The bucket a client publishes to names it as well:
  `<tenant name>-<environment name>-<page name>`.
- Data owned by a tenant and nothing smaller stops at the tenant directory.

The last segment is always the **data type**, owned exclusively by one subsystem, so
two subsystems of one service never share a directory:

```
/storage/local/data/tenants/<t>/environments/<e>/services/<s>/postgresql
/storage/local/backup/tenants/<t>/environments/<e>/services/<s>/pgbackrest
```

## Who owns the directories

A directory a container writes belongs to uid and gid **10000**, the account every
container in a deployed environment runs as (see the
[docker_quadlet](../../blcks-ansible/ansible_collections/blcks/cloud/roles/docker_quadlet/README.md)
role). That is the tenant data the controller writes, caddy's certificates, its
auto-saved configuration and its access logs, the log storage, and the shipper's
checkpoints. A directory a container only reads stays with `root`, and a
configuration file mounted into one is `root:10000` and mode `0640`, so the
container reads it and nothing else on the host does.

One account for every container is what lets them share a directory: the controller
writes the tenant files caddy serves, and caddy writes the access log the shipper
follows. Caddy creates that log file `0600`, so a shipper on any other account could
not read it.

## Every role takes a finished path

An ansible role receives absolute paths and joins nothing. It never learns a tenant,
environment or service id to build a path from, and declares no default for a path
data goes to - a default is the layout spelled a second time, inside the role.
Everything a role stores data under is therefore **required**, roots and device
included: `vector_service_data_dir` derived by `ModelConstants`, `storage_local_dir`
and `storage_volume_dir` filled by `StorageRole` from `StorageConstants`,
`storage_volume_device` resolved by the caller from the machine. Nothing is optional
for being knowable only late - `AnsibleRoles` takes a block that assembles its roles
when they are applied.

Two things a role may still do:

- **Name a location that is not ours to place** - `/etc/vector`, `/opt/<id>`,
  `/etc/postgresql/<version>/<instance>`, where the software or the FHS decides. No
  tenant data goes there.
- **Descend below the path it was given**, if what it appends is its own invariant
  and not an entity's identity: the postgres role appends `<instance id>/<version>`,
  because a cluster restores only into its own major version, and appends a digest of
  the repository passphrase to the pgBackRest path, because pgBackRest neither reads
  nor re-encrypts a repository written under another passphrase - a rotated key has to
  start a repository of its own.

## Where a path comes from

`ModelConstants` is the only place a storage path is assembled - typed entity ids in,
finished absolute path out. The directory names, the tenant chain and the two roots
sit below it in `StorageConstants` in `blcks-env-base`, reachable by the model, the blob
store and the roles alike, because `StorageRole` needs the root it prepares and cannot
reach the model. Two implementations of one layout can disagree, and a disagreement
puts a reader at a path the writer never wrote to - caddy serves a page from
`ModelConstants.pageDataDir`, built from the segments the page's own `BlobPath` is
built from, so it is rooted where the storage writes by construction.
