# Glossary conformance findings

Open findings from the review of 2026-09-21. The review compared the text that
a user reads against [doc/GLOSSARY.md](../GLOSSARY.md), on three surfaces: the
console catalogs, the texts that the controller sends or writes, and the help
and the output of the two CLI tools. Remove an item when it is fixed.

Nine of the thirteen findings are fixed: the word "instance" for a service, the
word "user" for a database user, the label of the provisioner status in the
CLI, the word "provider" for the identity provider, the three names of the
publish credentials, the word "workload" for a service, the three names of the
metrics, the words "Custom domains", and three small items (trailing spaces, the
`logText` of a deployment, and the words "Tenant / organization name").

## The activity log

A tenant reads the activity log, thus the words of the glossary apply to it.

- **The log writes "resource group".** The glossary says not to use **resource
  group** in the console or in the CLI. `Provisioner.kt:119` writes `planning
  changes for resource group <name>`. Lines 415 and 417 write it again, because
  `ResourceGroupEntity.logText()` starts with those words. Fix: write the
  entity that the run is about, or write these lines only to the application
  log.
- **The log writes provisioner words.** `Provisioner.kt:160` writes `parent
  resource for <resource> is missing`, and line 167 writes `<resource> is
  tainted`. The glossary has no entry for *parent resource* and none for
  *tainted*. A tenant can do nothing about either one. Fix: write what the run
  will do next, in the words of the glossary, or hold these lines back.
- **A kept resource has four names.** The glossary gives the term **kept
  resource**, and says that an apply and a destroy both record it in the
  activity log. The log records it in four different ways, and never by its
  name:
  - `Provisioner.kt:415` - `keeping <resource>, it outlives <resource group>`
  - `Provisioner.kt:417` - `keeping <resource>, <keeper> stands on it`
  - `Provisioner.kt:434` - `<resource> cannot be deleted and stays behind`
  - `DeploymentService.kt:546`, `ServerService.kt:521` and
    `EnvironmentService.kt:450` - `left behind, no provisioner destroys them:
    <resources>`

  Fix: use one sentence that has the term in it, for example `<resource> is a
  kept resource: it stays, because <reason>`.

## The console catalogs

- **The landing page offers "databases".** `messages.en.ts:269` writes `spin up
  managed PostgreSQL databases`. A **database** is one database in an instance.
  What a tenant makes is a **service**. `messages.de.ts:225` has the same text.
  Fix: write `start managed PostgreSQL services`.
- **The overview counts "managed services".** `messages.en.ts:993` counts
  `{count} managed service`, but the list next to it counts the same rows as
  services. Fix: count `{count} service`. The words "Managed services" in the
  text of the landing page are correct, because they are the offer and not a
  count of rows.

## The glossary itself

- **The glossary does not agree with itself about "rollout".** The section
  [Words we do not use](../GLOSSARY.md#words-we-do-not-use) says to write
  **deployment** and not *rollout*. But the definitions of **deployment**,
  **placement slot**, **deployment instance** and **vacant slot** all use the
  word "rollout" for the act to deploy something. The console follows the
  definitions. Fix: make the row of the table more narrow, for example `Do not
  write rollout for the record. A deployment is the record, and a rollout is
  the act that makes it.` This changes the glossary and not the texts, thus it
  needs a decision first.
