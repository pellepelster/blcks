# Glossary

This file gives the canonical words for blcks. Use these words in documentation,
in the console, in API names and in log messages. One thing has one name.

The definitions follow ASD-STE100 Simplified Technical English. The blcks words
themselves are technical names, and you keep them as they are written here.

## How to use this glossary

Find the thing you write about, then use its word. If two words are correct for
one thing, this file names the one to use.

The section [Words we do not use](#words-we-do-not-use) lists the words that
readers see most often in the wrong place, and what to write in their place.

## Tenants and users

**tenant** - A customer account. A tenant holds resource groups, environments,
domains and users. Every stored row belongs to one tenant.

**account** - The word for a tenant in the text that a tenant reads. Write
**tenant** in the model, in the API, in the code and in this documentation, and
write **account** only where the reader is the tenant, such as an activity log
line. The thing is the same thing.

**user** - A person who signs in to the console. A user belongs to one tenant.
Keycloak holds the login, and blcks holds the user row.

**resource group** - A container for services in a tenant. Every tenant has a
default resource group. The provisioner has a different thing with this name, so
write **provisioner resource group** when you write about the provisioner.

**environment** - A place in a tenant where services run. Every tenant has a
default environment. An environment holds servers and its own log project.
A tenant can add more environments in the console, and it gives each new one only
a name. The default environment stays the environment that the tenant registered
with.

How many environments one tenant can have, and how many servers one environment
can have, are settings of the installation (`solidblocks.limits`). They are the
same for every tenant of that installation. A create that reaches a limit is
refused with the code `LIMIT_REACHED`.

## Services

**service** - The thing a tenant runs. A service belongs to a resource group. A
service has a type and a configuration.

**service type** - The kind of a service. The type is a word such as `pages`,
`java-spring` or `postgresql-standalone`. One `ServiceManager` in the controller
owns each type.

**pages** - The service type for static websites. A page has one bucket for each
environment, and it serves the files of that bucket on the domains that are assigned
to that environment.

**java-spring** - The service type for Spring Boot applications. The service runs
the jar or the distribution archive that the tenant uploads. The service declares
one port, which is the port that the application listens on. The tenant can set
environment variables for the application. Names that start with `BLCKS_` belong
to links, and `JAVA_TOOL_OPTIONS` belongs to the JVM metrics.

**postgresql-standalone** - The service type for PostgreSQL databases. The
service runs one instance on the machine of its deployment.

**link** - A connection from one service to a second service of the same tenant.
The service that links gets environment variables from the target service. A link
is part of the configuration of the service that links, so each configuration
version has its own links.

A link gives the address of the machine of the target service: the **private
address** of the machine if the provider has a **private network**, and the
address that the machine reported if not. That address is available only in one
environment at one provider. Thus blcks refuses a rollout if
the target service does not run in the same environment, or if the two services run
on machines of different providers. blcks does this check at the rollout, because a
service gets an environment only from a deployment.

**link variable group** - A set of environment variables that a service gives to a
service that links to it, for example the connection, the superuser, or one
database. The tenant selects the groups in the link dialog. The name of each
variable starts with `BLCKS_`, then the name of the target service. The group of a
database gives the database, its admin user and that user's password.

**instance** - One PostgreSQL cluster that the `postgres_standalone` role
installs. Do not use this word for a machine.

**database** - One PostgreSQL database in an instance. A service says which
databases its instance holds. Do not use this word for the instance, and do not
use it for the store that holds the blcks rows.

**superuser** - The account that the `postgres_standalone` role makes in an
instance. It is the account that blcks makes databases and roles with.

**owner** - The role that a database belongs to. Each database has an owner with
the same name as the database, and blcks makes the two together.

**admin user** - The role that blcks makes with a database, named `<database>_admin`. It
has an admin grant on its database, and it is the account that a link to the service
gives to the service that links. Do not use this word for the superuser, which is the
account of the instance.

**database user** - A role that blcks gives access to one database. A database
user does not own the database. Write **database user** and not "user", because
a user is a person who signs in to the console.

**grant** - The permissions that a database user has in its database. A grant is
one or more of admin, read and write. Admin includes read and write.

## Deployments and machines

**service environment** - A service as it exists in one environment. The first
deployment of the pair makes it. It holds what stays the same across rollouts:
the placement of the service, and the secrets of that service in that
environment. The service environment is the only place that says which servers a
service uses in an environment.

**placement slot** - One machine a service environment runs on, and the part that
machine plays. A slot has a role and an index, and the name of its machine is made
from them. A slot outlives a rollout, so a redeploy lands on the machines the pair
already has. A server fills one slot.

**vacant slot** - A placement slot whose machine was destroyed. The pair does not
run on it, so the next deployment names a server type and brings a machine, which
takes the slot over. The slot keeps its wireguard identity, so the connect devices
that trust it keep working.

**deployment** - One rollout of a service into an environment. A deployment holds
the configuration version to roll out. It records the machines it ran on as its
deployment instances, which it reads from the placement of its service environment.

**deployment instance** - One rollout on one machine. A deployment has one instance
for each placement slot of its pair. The instance carries the role and the index of
that slot, and it is what an ansible run of the rollout is identified by.

**active deployment** - The deployment of a service that a newer one did not
replace. It is what the service runs now.

**superseded deployment** - A deployment that a newer deployment replaced. It
stays as history, and nothing reconciles it again.

**undeploy** - Remove the active deployment of a service from an environment. The
console shows this action as "Delete". The request stops the deployment's diff,
apply and health check jobs and starts its destroy job, which removes the
resources of the deployment: the provider resources go, and the roles the
deployment applied to its server are run in their removal mode - a java service
is stopped and taken off the machine, a PostgreSQL instance is stopped after a
final backup and keeps its data. The machine goes too: it was made for the
deployment and is named after it, so the delete of the deployment asks for the
delete of the machines of the pair, and leaves the slots vacant. A resource that
no provisioner can destroy stays behind, and the activity log names it. While the
undeploy runs, the deployment takes no takeout, and no new deployment supersedes
it. blcks refuses the undeploy while a service that links to this service runs in
the same environment, because that deployment reads its variables from this one.
A link in a configuration version that runs nowhere, or only in a different
environment, does not block the undeploy. Undeploy or unlink the linking service
first.

**deleted deployment** - A deployment whose undeploy is complete. It stays as
history, like a superseded deployment, and the service can be deployed into the
environment again. That deployment is a first deployment again: it names a server
type and brings a machine. It waits for the machine of the deleted deployment to
be destroyed, because the two would carry the same name.

**delete request** - A request to remove a deployment, a server, an environment
or a tenant, recorded on the row itself so it survives a restart. The entity's
diff, apply and health check jobs stop and its destroy job takes over; the
destroy job repeats until every resource it can remove is gone and then records
that the delete is complete. An entity whose delete was requested is still
active - it holds its resources until the destroy is through. At the start,
blcks makes a destroy job for each entity whose delete was requested and is not
yet complete.

A tenant makes the request for a deployment, for a server of its own, or for an
environment. blcks makes it for the machine that an undeploy leaves without a
deployment, in the same transaction that records the delete of the deployment.
An administrator makes it for a tenant.

While a deployment of a service in an environment is deleted, blcks refuses a new
deployment of that service in that environment. The refusal starts with the delete
request and ends when the machine is gone.

**delete order** - A deployment goes before the server it runs on, and a server
before its environment. A server delete is refused while a service is deployed
on it; an environment delete is refused while it holds a server or a deployed
service. Each refusal names what has to go first. An undeploy keeps the order by
itself: it asks for the delete of the machine only after the deployment is
deleted.

A tenant goes after everything it holds. Its destroy job keeps the order for it:
it asks one family of entities at a time to start its delete - the deployments,
then the services, then the servers, then the domains, then the environments -
and asks the next family only when the one before it is done.

**tenant delete** - The removal of a tenant and everything below it. The delete
request starts it, the destroy job of the tenant takes the families of entities
apart in the delete order, and the wipe closes it.

**kept resource** - A provisioned resource blcks never removes. A destroy leaves it,
and leaves what it stands on with it; an apply that could only satisfy a change by
building it again writes what it can in place instead. Both say so in the activity
log, and neither fails the run. The environment's backup bucket is one, so the
backups of a tenant outlive its account. After that the resource is nobody's to
remove but an operator's.

**wipe** - The last step of a tenant delete: what every system stores for the
tenant outside the database goes, then the rows of the tenant go in one
transaction, then its scheduled jobs. The tenant does not exist after it. A wipe
that fails leaves the tenant in place and is repeated by the next run of the
destroy job. It is not reachable on its own: only a delete request leads to it,
so a tenant never loses the rows that find what it provisioned.

**server** - A machine at a provider. A service environment owns the servers its
service runs on, one for each placement slot, and a server belongs to one service
environment. An environment can also own servers of its own.

**server type** - The size of a machine: the cpus, the memory and the disk.
Server types are global, and not part of a tenant.

**private network** - The network that the machines of one environment share at
their provider. blcks makes one network and one subnet for each environment, and
each machine of that environment gets an address in that subnet. A provider that
has no such network, libvirt for example, makes none, and its machines use the
network of the host.

**private address** - The address of one machine on the private network of its
environment. blcks gives the address when it makes the server, and the machine
keeps it. This is not the address that a person or a service outside the
environment connects to.

**ssh host identity** - The ssh key pair that a machine answers with. blcks makes
the key pair when it makes the server, and cloud-init installs the private half on
the first boot of the machine. Each client uses the public half to make sure that
it speaks to the correct machine. Do not write *host key* for the pair; write
**ssh host identity** for the pair, and **host public key** or **host private key**
for one half. See [ADR 0003](adr/0003-pre-generated-ssh-host-identity.md).

**provider** - The place that machines come from. A provider has a **provider
type**, such as `hetzner-cloud`, `libvirt` or `aws`, and a name, which is its
key and which is unique. An installation can register more than one provider of
one type.

**provider description** - One line of free text that says what a provider is,
in the words a tenant understands, for example *Hetzner Cloud, Falkenstein*. An
operator writes it when it registers the provider, and it is optional. The
console groups the server types by provider name and shows the description next
to that name where there is one.

**SBOM** - The list of the software that one machine has installed. The machine
makes the SBOM with syft after it installs its updates, and it sends the SBOM to
the controller. Write **SBOM** and not *bill of materials* and not *inventory*.
The console shows the SBOM of a machine on the **SBOM** tab of the server.

**syft report** - One SBOM document that one machine sent, as the machine wrote
it. A machine sends one report for each of the two formats, CycloneDX and SPDX,
for each scan. The controller keeps every report, thus it can compare two scans.
Only the newest report says what the machine has installed now.

**package** - One piece of software in an SBOM, such as `openssl`. A package has
a name, a version and a package URL. Do not write *component* or *dependency* for
this; those are the words of the two SBOM formats, and **package** is the word
that blcks uses for both.

**domain** - A DNS name that a tenant owns. A domain is assigned to one service in
one environment.

**domain assignment** - The record that a domain serves one service in one
environment. A domain has one assignment or none. The environment does not have to
have a deployment: you assign a domain before the first rollout, and the domain shows
the maintenance page until the environment has a deployment.

**endpoint** - One address at which a service is reached, in one environment. A
service that runs in more than one environment has one endpoint for each. The
console shows the endpoints of a service on its **Endpoints** tab: for `pages` the
addresses that serve the site, for `java-spring` the address of the public port,
and for `postgresql-standalone` the host, the port and the accounts of that
environment's cluster. Do not write **connection** for this; a connection is what a
client makes to an endpoint, and **connect** is the tunnel feature.

**public port** - The one port of a service that the web server in front of it
serves to the world. A service has one public port or none, because one domain
reaches one port. Only an http port can be public. Do not confuse this with an
**exported port**, which is a port that a connect device can reach through a
tunnel.

**service domain** - The name that blcks gives to a service of its own, with the
shape `<service>.<environment>.<tenant>.<root domain>`. blcks makes the name when
it rolls the service out, and the tenant does not own it and does not select it. A
domain is a name that the tenant owns; a service domain is a name that blcks
publishes. A rollout publishes a service domain only if the provider holds the dns
of the root domain, and only for a service that has an http port.

**root domain** - The domain that holds all the names of one blcks installation,
for example `blcks.de`. The names of the platform (`api`, `console`, `idp`, `s3`)
and each service domain are below it.

## Connect

**connect** - The way a tenant reaches a service that listens only on its own
machine. The CLI opens a local port and sends what it receives through a tunnel to
the machine.

**CLI** - The `blcks-cli` command line tool. A tenant uses it to connect. Write
**admin CLI** for the tool of an operator. The console holds a page that gives the
binary for each operating system, which caddy serves as a static file.

**connect device** - One machine that a tenant connects from. The device makes its
own key and sends only the public half. blcks installs the device as a peer on the
machines of that tenant. A device keeps its address for as long as it is enrolled.

**tunnel** - The wireguard connection between a connect device and one machine. The
CLI runs the tunnel in its own process. There is no network interface and no route
on the device, and no other program on the device can use the tunnel.

**exported port** - A port that a service type says a connect device can reach. Each
port has a name, and the person selects the port by that name. The list tells the
person what is worth a connection; it is not a permission.

**peer** - One side of a tunnel, as wireguard names it. A machine holds one peer for
each connect device of its tenant.

## Identifiers

Each entity has three identifiers. Keep each one in its wrapper class, and do not
carry it as a `String` or a `UUID`.

**entity id** - The primary key of an entity, a UUID. The wrapper class is
`<Entity>Id`.

**resource id** - The short id that an entity has outside the database: twelve
characters from `a-z` and `0-9`. It goes into paths, log labels, machine tokens
and role variables. The wrapper class is `<Entity>ResourceId`.

**entity name** - The name that a person types. A name is unique in its parent,
and it does not change after the entity exists. The wrapper class is
`<Entity>Name`.

**srn** - A permission string with the shape
`srn:<service>:<tenant>:<resourceGroup>:<environment>:<name>`. Names go into it
as they are, and this is why names have a limited character set.

**provisioner run** - One run of the provisioner. Its resource id groups
everything that the run reported.

## Configuration

**configuration** - The JSON document of a service. The service type gives it its
shape.

**configuration version** - Each saved change makes a new version. Versions start
at 0, and each change adds one. A deployment holds the version to roll out.

**frontend configuration** - What the console shows for a service type: the
create wizard and the editor.

**create wizard** - The steps that the console shows to make a service. The
tenant sets here what the service needs before it exists.

**editor** - The form that the console shows to change a service.

**configuration option** - One input in the wizard or in the editor, such as a
text field or a dropdown. An option that is readonly shows its value, but the
tenant cannot change it.

**artifact** - A file that a tenant uploads for an entity, such as the jar of a
java-spring service. An artifact has a type and a generation. The controller reads
the format of an artifact one time, when the tenant uploads it, and keeps the
format with the artifact. An upload that the service cannot run is refused.

**generation** - One upload of an artifact. An artifact type that keeps history
keeps each generation, and a deployment can hold an older one. A secret also has
generations; write **secret generation** for those.

## Storage

**binary storage** - The store for each file that blcks keeps. Code writes to it
with a blob path, and not with a filesystem path.

**blob path** - The address of a file in the binary storage. The path starts at
the tenant, so a file outside a tenant has no address.

**storage type** - `local` or `volume`. Local storage lives and dies with the
machine. Volume storage comes over the network, and it stays.

**storage root** - The mount point of one storage type, `/storage/<type>`.
Nothing is stored at `/storage`.

**data root** - `/storage/<type>/data`, where the live data is. This is what a
service reads and writes while it runs.

**backup root** - `/storage/<type>/backup`, where the backup repositories are.
This is what a restore reads.

**data type** - The last part of a machine path, such as `postgresql`, `vector`
or `caddy`. One subsystem owns each data type.

**takeout** - An archive of the data of a deployment. A tenant asks for a
takeout, and downloads it when it is complete. A deployment holds one takeout at
a time, and can be asked for another only so often, which
`solidblocks.takeout.request-limit` sets.

**export** - The word for a takeout in the text that a tenant reads. The console
shows the **Exports** tab, the **Create export** button and the archive as an
export. Write **takeout** in the model, in the API and in the code. The thing is
the same thing.

**pgBackRest backup** - A copy of a PostgreSQL cluster in the pgBackRest
repository of its instance. A timer on the server makes the backups, and a
restore reads them there. This is the one place where the word "backup" is
correct, because it is the word of the tool. A backup is not a takeout: a tenant
does not download a backup.

**recovery window** - How far back a restore of an instance may reach, in days.
It is what a tenant chooses, and the pgBackRest retention counts are derived from
it and from the backup schedule. A repository reaches its window as its backups
build up, so a new instance answers for less than the window it is given.

**stanza** - The name pgBackRest keeps the backups of one instance under. The
stanza is the id of the instance on its server.

**pgBackRest repository** - Where the backups of one instance are kept: a path in
the object storage bucket of the environment the instance runs in. A repository
holds the backups of one passphrase. A rotated backup encryption key therefore
gives the instance a repository of its own, because pgBackRest neither reads nor
re-encrypts a repository that was written under a different passphrase.

**secret** - A value that blcks keeps encrypted, such as an SSH key or a
password. A secret has a type and one owning entity. The owner can be a
provider, an environment, a server, a service environment or a placement slot.
A secret of a service environment belongs to that service in that one
environment only, so two environments of a service do not share it. A secret of
a placement slot belongs to the slot and not to the machine in it, so a
replacement machine answers with the same one.

**credentials** - The values that a tenant uses to connect to a service or to
publish into it, such as the S3 key pair of a page or the host, the user and
the password of a database. The values are secrets that the console shows.
Write **credentials** where the reader uses the values, and **secret** where
blcks keeps them.

**secret generation** - One value of a secret. A secret starts at generation 1,
and a rotation retires the generation before it and makes the next one. A type
that keeps its history keeps the retired generations; the other types keep the
last one only. Write **secret generation** and not "generation", because a
generation is also one upload of an artifact.

**secret rotation** - The action that makes the next secret generation of a
service in one environment. A tenant starts it in the console. The rotation
writes a configuration version that carries the new secrets, and the deployment
of that version is what puts them in place. The environments of a service each
hold their own secrets, so a rotation is always of one environment.

**secret key version** - The number of one key that the controller encrypts
secrets with. The operator of an installation sets the keys, not a tenant. The
highest version encrypts. At startup, the controller encrypts again each secret
that uses a lower version. This changes no secret generation, and it is not a
secret rotation.

**pinned generation** - The secret generation that one deployment rolled
out with. A deployment records it when it is made, in the same way that it
records its configuration version. Everything that reads what a deployment runs
reads the pinned generation, so a rotation does not reach a deployment that ran
before it.

## The provisioner

**provisioner** - The part that makes the infrastructure agree with the model.

**diff** - The comparison of what the model says with what the provider has. A
diff job makes it, and it finds the resources that are missing or changed.

**apply** - The run that makes the missing or changed resources. An apply job
makes it, and a diff job starts that job.

**role** - An ansible role in the `blcks.cloud` collection. A role receives
absolute paths that are complete, and it joins no path parts of its own.

## Logs, metrics, health and status

**log store** - The VictoriaLogs store of an environment. Machines send their
journals to it, and the console reads them back.

**metrics store** - The VictoriaMetrics store of an environment. Machines send
their readings to it, and the console reads them back for the metrics tab. An
installation that has no metrics store collects no readings, and the controller
then installs no exporter.

**rollout marker** - A dashed line across every chart of a metrics tab, at the
moment a deployment was made. The console draws one for each deployment of the
service into the environment that falls in the window, the deployment the tab is
about included, because the readings are the machine's and the machine outlives
a rollout. The moment is when the tenant asked for the deployment; the apply
that follows is not one instant. A row above the charts names each marker and
links to its deployment, and the tooltip of the bucket a rollout fell in names
it too.

**exporter** - A program that gives the readings of one thing as prometheus
text, for a scraper to read. blcks installs an exporter beside a database, and
attaches one to a java application as a javaagent. An exporter listens on the
loopback, because the only reader is the shipper on the same machine.

**scrape endpoint** - The address a shipper reads an exporter at. The service
that installs the exporter states the address, and the shipper reads it as often
as it samples the machine.

**logs tenant** - The account and project pair that the log store files records
under. The root pair is `0/0`, and only the platform writes to it.

**health** - Whether an entity answers now. The values are `healthy`, `unhealthy`
and `unknown`; `not_checked` for a service type that takes no readings. A
deployment gets no reading before its first rollout is complete: the machine
answers before what runs on it is installed, thus a reading taken in that time
tells nothing. Until then the health of the deployment is `unknown`, and the
status says that the rollout is in progress.

**status** - What the last reconcile of an entity found: `pending` when there is
work to do, `working` while it is done, `waiting` when the entity above is not
ready, `error` when it failed, `unknown` before the first reconcile. When there
is nothing to do a deployment and a server say `idle`; the other entities say
`ok`. A status says whether work is going on; the health says whether the entity
answers.

A deployment says `waiting` while its server is not reconciled, or while the
machine does not answer, because no job of the deployment can start before the
machine is ready. Thus the console shows the rollout as blocked, and not as
`unknown`. The activity log of the deployment names the machine that it waits
for. A service type that needs no machine, `pages` for example, waits for
nothing and never says `waiting`. A status is kept across a restart of the
controller, and it is written again only when it changes, thus the record of an
entity shows when it reached each status. One exception: a run that the stop
of the controller interrupted leaves `working`. When the controller starts, it
sets these entities to `pending`, thus the next reconcile does the work again.
The activity log of the entity shows this change as a warning.

**activity log** - The record of what changed for an entity. The console shows
it for the whole account, and for a service, a deployment and a server. A tenant
reads it.

## Parts of the system

**console** - The Angular application that a tenant uses.

**controller** - The Spring Boot application that holds the API, the model and
the jobs.

**admin CLI** - The `blcks-admin-cli` command line tool. An operator uses it for
the admin API, where a person types names.

**static files** - The files of the platform that caddy serves at
`static.<root domain>`. They are the files in the `static` directory of the
repository, and they belong to no tenant. The files of a tenant are not static
files; write **pages** for the service type that serves them.

## Words we do not use

| Do not write     | Write       | Why                                                     |
| ---------------- | ----------- | ------------------------------------------------------- |
| customer         | tenant      | The account is a tenant in the model and in the API.    |
| app, application | service     | An application is what a service runs, not the service. |
| VM, node, host   | server      | A machine of a tenant is a server.                      |
| instance         | server      | An instance is a PostgreSQL cluster.                    |
| release, rollout | deployment  | One rollout of a service is a deployment.               |
| backup           | takeout     | A takeout is the archive that a tenant asks for.        |
| slug, key        | resource id | The short id of an entity is a resource id.             |
| connection       | endpoint    | An address at which a service is reached is an endpoint.|
| bucket path      | blob path   | A file in the binary storage has a blob path.           |
| workspace        | account     | A tenant reads "account"; the code writes "tenant".     |
