# Glossary conformance findings

Open findings from two reviews of the text that a user reads. The first, of
2026-09-21, compared it against [GLOSSARY.md](../architecture/GLOSSARY.md), on three
surfaces: the console catalogs, the texts that the controller sends or writes,
and the help and the output of the two CLI tools. The second, of 2026-09-22,
compared the entity lists and views of the CLI with those of the console. Its
findings are in [The CLI and the console show different fields](#the-cli-and-the-console-show-different-fields).

Each finding has a number, which is unique in this file and does not change. A
finding that has a clear fix has a **Fix**. Remove an item when it is fixed, and
do not give its number to a different finding.

Nine of the thirteen findings of the first review are fixed: the word "instance"
for a service, the word "user" for a database user, the label of the provisioner
status in the CLI, the word "provider" for the identity provider, the three
names of the publish credentials, the word "workload" for a service, the three
names of the metrics, the words "Custom domains", and three small items
(trailing spaces, the `logText` of a deployment, and the words "Tenant /
organization name").

Four findings of the second review are fixed, and have no number here: the three
words for a vcpu, the value `not_checked` the CLI printed as it arrived, the
words "Type" and "service type" for the type of the service a deployment rolls
out, and the word "sha256".

A second check on the same day corrected G1 and G2. The first text of these
findings named `Provisioner.kt:119`, `:160` and `:167`. The diff job and the
apply job call the provisioner with `ActivityLogContext.loggerOnly()`, so these
three lines go to the application log only, and a tenant does not read them.
What a tenant reads comes from `recordDiff` and from the destroy job.

## The activity log

A tenant reads the activity log, thus the words of the glossary apply to it.

- **G1 - The log writes provisioner words.** `BaseResourceGroupDiffJob.recordDiff`
  writes the lines of `ResourceDiff.activityLogEntries()`
  (`blcks-api/.../api/diff/ResourceDiff.kt:57-62`): `resource <resource> has
  changes`, `resource <resource> is missing` and `resource <resource> is
  tainted`. The resource is an internal name, such as `vm '<name>'` or `ansible
  roles '<name>'`. The glossary has no entry for *tainted*, and a tenant can do
  nothing about these lines. P24 in
  [pre-release-review.md](pre-release-review.md) is the same finding.
  **Fix:** write these lines to the application log only, and write one line in
  the words of the glossary to the activity log, such as `changes found for
  <entity>`.
- **G2 - The destroy log writes "resource group".** The glossary says not to use
  **resource group** in the console or in the CLI. The destroy job gives the
  provisioner a context that writes to the activity log. `Provisioner.kt:399`
  writes `destroying resource group '<name>'`, and `Provisioner.kt:415` writes
  `keeping <resource>, it outlives resource group '<name>'`.
  **Fix:** name the entity that is deleted in place of the resource group. G3
  changes the same line.
- **G3 - A kept resource has four names.** The glossary gives the term **kept
  resource**, and says that an apply and a destroy both record it in the
  activity log. The log records it in four different ways, and never by its
  name:
  - `Provisioner.kt:415` - `keeping <resource>, it outlives <resource group>`
  - `Provisioner.kt:417` - `keeping <resource>, <keeper> stands on it`
  - `Provisioner.kt:434` - `<resource> cannot be deleted and stays behind`
  - `DeploymentService.kt:546`, `ServerService.kt:521` and
    `EnvironmentService.kt:450` - `left behind, no provisioner destroys them:
    <resources>`

  **Fix:** use one sentence that has the term in it, for example `<resource> is
  a kept resource: it stays, because <reason>`.

## The console catalogs

- **G4 - The landing page offers "databases".** `messages.en.ts:269` writes
  `spin up managed PostgreSQL databases`. A **database** is one database in an
  instance. What a tenant makes is a **service**. `messages.de.ts:225` has the
  same text.
  **Fix:** write `start managed PostgreSQL services`, and `starten Sie
  verwaltete PostgreSQL-Services` in German.
- **G5 - The overview counts "managed services".** `messages.en.ts:993` counts
  `{count} managed service`, but the list next to it counts the same rows as
  services. The words "Managed services" in the text of the landing page are
  correct, because they are the offer and not a count of rows.
  **Fix:** count `{count} service`, and `{count} Service` in German.

## The CLI and the console show different fields

The review of 2026-09-22 compared `blcks-cli` with the console, entity by
entity. The words themselves agree, and four that did not are fixed. What is
left is a different thing: a fact one surface shows and the other does not. None
of these is a wording error, thus each one needs a decision about the product
before it can be a fix.

The case of a label is not a finding. The CLI writes a label in lowercase and
the console in sentence case, which is consistent inside each surface.

- **G7 - The console never names a provider.** `server-types list` prints the
  name of the provider (`aws-shared`) and its type. The console prints the type
  in the server list, and the **provider description** as the group title of the
  server type picker. The glossary says the description is "in the words a
  tenant understands", so the CLI showing a name is the half that looks wrong.
  P31 of [pre-release-review.md](pre-release-review.md) says the same about the
  seed. Decide: does a tenant ever read the name of a provider?
- **G8 - The CLI prints a status of a service that says nothing.** `services
  list` and `services get` print the provisioner status and the health of the
  service row. The console prints neither, and says why in
  `entity-overview-panel.html`: a service is `ok` and `healthy` as an entity
  whatever runs, so what a reader means is what the rollouts report. The console
  shows one row per environment instead. Decide: print that rollup in the CLI,
  or drop the two columns.
- **G9 - The console shows `created` in no list.** The CLI prints it in every
  list. The console shows it in the overview panel of a view alone.
- **G10 - The resource id is a column of one console list.** The CLI prints it
  for every entity, and it is what the other CLI commands take. The console
  prints it in the environments list alone, so a reader who wants it for a CLI
  command must find it elsewhere.
- **G11 - The CLI cannot read a server.** The console has a servers list and a
  server view, with the provider type, the server type, the vcpus, the memory,
  the disk, the deployment, the provisioner status and the health. The CLI has
  environments, services, java-spring, deployments, domains and server types,
  and no servers. `deployments get` names the server of a deployment, but
  nothing reads one on its own.
- **G12 - The lifecycle of an entity is in the CLI alone.** `deployments get`
  prints `superseded by`, `deletion requested` and `deleted`, and `environments
  get` prints `default`. The console shows a delete through the provisioner
  status and the word "deleting", and shows the rest nowhere.
- **G13 - The CLI reads more of an artifact.** The CLI prints the artifact, its
  resource id, its generation, the file name, the content type, the size, the
  checksum, when it was created, and whether a deployment holds it. The console
  shows the file name and the checksum in the configuration tab, and names one
  upload "Upload {generation}" in the editor, which is deliberate: it counts
  uploads and not the configuration versions of the service. This one is
  probably correct as it stands, and is written down so that it is not raised
  again.

## The glossary itself

- **G6 - The glossary does not agree with itself about "rollout".** The section
  [Words we do not use](../architecture/GLOSSARY.md#words-we-do-not-use) says to write
  **deployment** and not *rollout*. But the definitions of **deployment**,
  **placement slot**, **deployment instance** and **vacant slot** all use the
  word "rollout" for the act to deploy something. The console follows the
  definitions. A possible fix makes the row of the table more narrow, for
  example `Do not write rollout for the record. A deployment is the record, and
  a rollout is the act that makes it.` This changes the glossary and not the
  texts, thus it needs a decision first.
