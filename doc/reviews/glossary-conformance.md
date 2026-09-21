# Glossary conformance findings

Open findings from the review of 2026-09-21. The review compared the text that
a user reads against [doc/GLOSSARY.md](../GLOSSARY.md), on three surfaces: the
console catalogs, the texts that the controller sends or writes, and the help
and the output of the two CLI tools.

Each finding has a number, which is unique in this file and does not change. A
finding that has a clear fix has a **Fix**. Remove an item when it is fixed, and
do not give its number to a different finding.

Nine of the thirteen findings of the review are fixed: the word "instance" for a
service, the word "user" for a database user, the label of the provisioner
status in the CLI, the word "provider" for the identity provider, the three
names of the publish credentials, the word "workload" for a service, the three
names of the metrics, the words "Custom domains", and three small items
(trailing spaces, the `logText` of a deployment, and the words "Tenant /
organization name").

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

## The glossary itself

- **G6 - The glossary does not agree with itself about "rollout".** The section
  [Words we do not use](../GLOSSARY.md#words-we-do-not-use) says to write
  **deployment** and not *rollout*. But the definitions of **deployment**,
  **placement slot**, **deployment instance** and **vacant slot** all use the
  word "rollout" for the act to deploy something. The console follows the
  definitions. A possible fix makes the row of the table more narrow, for
  example `Do not write rollout for the record. A deployment is the record, and
  a rollout is the act that makes it.` This changes the glossary and not the
  texts, thus it needs a decision first.
