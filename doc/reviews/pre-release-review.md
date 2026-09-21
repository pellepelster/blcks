# Pre-release review

Rechecked against the code on 2026-09-19 and on 2026-09-21. Fixed findings are removed. A finding
that a developer can fix without a product decision has a **Fix**. The findings that need a
decision are in the first section.

Each finding has a number, which is unique in this file and does not change. Remove an item when it
is fixed, and do not give its number to a different finding.

P1, the phone width, is fixed: the side bar lies over the content below the lg breakpoint, the
shell is `100dvh`, and a table scrolls in its card. FRONTEND.md holds the rule and 360 px as the
reference width. Its number is not given to another finding.

The check of 2026-09-21 removed these fixed parts: the words "Read, roll out and reach" and the
deploy help of the CLI, the texts "got an invalid ... from Solidblocks", the developer section of the
CLI README, the words "Database users" and the trailing spaces in `PostgresqlStandaloneService.kt`,
and the group title of the server type picker.

## Needs a decision

- **P2 - Backend texts are English only.** API errors, activity log lines, the takeout error, the
  link variable groups, the connect port texts, the chart titles and 10 of the 11 PostgreSQL metric
  lines reach a German reader in English. Decide: translate in the backend (it already receives
  `Accept-Language`), or map the error `code` and a message key to catalog texts in the console.
  Also decide whether this blocks the release.
- **P3 - No delete for environments and servers.** The console can delete services, deployments and
  domains, but not environments and servers. Confirm that this is intended.
- **P4 - Resource ids in the activity log.** "user created (<resource id>)"
  (`TenantProvisioner.kt:40`) names the user by resource id so that no PII is written. A readable
  text needs a PII-safe choice.
- **P5 - Health of a DNS record.** The API field `health` of a DNS record holds OK, MISSING or
  MISMATCH, which are not health values of the glossary. The console shows them as a status already;
  renaming the field changes the API.
- **P6 - Solidblocks pages on the domains of a tenant.** Caddy serves the maintenance, 404 and 403
  pages, with the Solidblocks brand and the support chat, also on the domains of a tenant. Decide
  whether a tenant domain gets a neutral page instead.

## Console

- **P7 - The service wizard shows the type two times, and Back on step 1.** The backend title
  ("PostgreSQL") is the title and the type is the subtitle; Back is shown and disabled.
  **Fix:** title "Create {type} service" / "{type}-Service erstellen", `create.description` as the
  subtitle; `wizard-shell.html` renders Back only when it is not the first step.
- **P8 - An explanation is only in a `title`.** The single export button (`pendingHint`), the
  environment chip of a service row (`service-environments-cell.ts`) and the health timestamp of the
  overview panel. FRONTEND.md forbids this.
  **Fix:** `pendingHint` as secondary text beside the button; a `visually-hidden` span in the chip;
  the health time as a small secondary line.
- **P9 - The configuration tab repeats a heading as a label** ("Ports" above "PORTS"), and an empty
  list of environment variables shows nothing where the rule is `-`.
  **Fix:** in `service-view.ts`, leave out the entry label when it equals the section title, and let
  `format()` return `-` for an object with no keys.
- **P10 - The language switch is a flag with no text**, and the German console shows an EU flag for
  English.
  **Fix:** `locale-switcher.html` shows the name of the other language as text: "Deutsch" /
  "English".
- **P11 - Dates and numbers use the locale of the browser.** `toLocaleString(undefined, …)` in
  `shared/local-date-time.pipe.ts`, `shared/format.ts`, `shared/charts/chart-config.ts` and
  `deployments/deployment-metrics/deployment-metrics.ts`.
  **Fix:** pass the locale of `Translations`.


## Console texts, German

The file is `../../blcks-frontend/src/app/i18n/messages.de.ts`.

- **P12 - `services.rotateSecrets.rotated` has no `{version}`.**
  **Fix:** "Die Secrets von {environment} wurden rotiert. Version {version} enthält sie."
- **P13 - The service view help has 2 of 3 paragraphs**, and says "Eine Website zeigt die Zugriffe".
  **Fix:** paragraph 2: "Die Tabs hängen vom Service-Typ ab: Eine Website wird veröffentlicht, eine
  PostgreSQL-Instanz hat Backups, ein Service auf eigenem Server hat Logs und einen Tunnel. Ein Tab,
  der ein Environment liest, lässt Sie es oben auswählen." Paragraph 3: "Die Schaltfläche Ältere
  Version öffnet die Seite der Version davor."
- **P14 - The provisioner status is explained in English** (`glossary.provisionerStatus.text`).
  **Fix:** "Was Solidblocks gerade tut: ruhend, wenn nichts zu tun ist, ausstehend oder in Arbeit,
  während es etwas ändert, Fehler, wenn eine Änderung fehlgeschlagen ist."
- **P15 - Words.** **Fix:** "Provisioner Status" → "Provisioner-Status" (column and glossary title);
  "Log Level" → "Log-Level"; "Object Storage" → "Objektspeicher"; "in der Console" → "in der
  Konsole"; "Resource ID" → "Ressourcen-ID"; the severity column "Level" → "Schweregrad", the log
  level stays "Level"; `postgresql.backups.deploying` "wird noch erstellt" → "wird noch ausgerollt";
  `domains.verify.title` "Status" → "Prüfung"; `services.connect.command` → "Befehl";
  `dynamicForm.entityList.loadFailed` → "Die Einträge für {label} konnten nicht geladen werden.";
  `tutorial/wuphf.de.md` "Artefakt hochladen" → "Anwendungsarchiv hochladen".
- **P16 - German adds what English does not say.**
  **Fix:** remove "wie z. B. Metriken und Logs" (glossary `serviceType`), "und kann diese direkt
  erreichen" (glossary `link`) and "Hugo-" in "Hugo-Site-Konfiguration".
- **P17 - German says "Jedes Deployment schreibt hierher"** where English says "Every reconcile
  run".
  **Fix:** "Jeder Abgleich schreibt hierher: …", in the deployment and the server activity log help.
- **P18 - "wird regelmäßig gescannt" and "scannt sich selbst"** describe the same thing two ways.
  **Fix:** "Der Server scannt sich selbst, nachdem er Updates installiert hat" in the SBOM help and
  the glossary.
- **P19 - About 28 texts are shorter than the English text.**
  **Fix:** translate the missing sentence or clause in each:
  - `activityLog.list.subtitle` ("Damit prüfen Sie, was ein Deployment getan hat oder wann etwas
    schiefging.");
  - `environments.list.subtitle` and `environments.view.help` (the lifecycle sentence, "Der Name ist
    alles, was Sie setzen; …");
  - `deployments.view.subtitle`, `deployments.list.subtitle`;
  - the domain view subtitle and help, the domain configuration help;
  - the metrics help ("Die Zeile über den Diagrammen nennt jedes und verlinkt darauf.");
  - the server help summary and activity log body, the SBOM summary and description;
  - `services.list.subtitle`;
  - the service tab help for connect, logs, activity log and backups;
  - `view.artifact.errorText`, `view.link.errorText`, `cli.intro`, `notFound.text`.
- **P20 - The German configuration texts leave out sentences** (`services.configuration`).
  **Fix:** add them:
  - artifact: "Ein Upload behält die vorherige Datei, damit ein Deployment darauf bleiben kann."
  - ports: "Ein Service hat einen Port."
  - environment: "Namen, die mit BLCKS_ beginnen, setzen Links, und JAVA_TOOL_OPTIONS setzen die
    JVM-Metriken."
  - databases: the maximum number of databases of an instance.
  - JVM metrics: the sentences after "Klassen".
  - `steps.instance.description`: "Erste Konfiguration der PostgreSQL-Instanz".


## CLI

- **P21 - The help shows internal words and installations.**
  **Fix:**
  - `connect.go:59` → "…is added as a peer on the server of the service, which takes a minute or so."
  - `service.go:160` → "The server is created and set up after that, so …"
  - `servertype.go:45-46` → "Lists the server types this account can deploy onto, one row each, with
    the provider in a column."
  - Remove the `BLCKS_ENV=test` examples and the `test`/`local` list from the help.
- **P22 - Three error texts write "wireguard".** The help writes "WireGuard", but `tunnel.go:100`,
  `:105` and `:201` write "the wireguard device".
  **Fix:** "the WireGuard device" in the three texts.

## Texts of the controller

The paths are below `../../blcks-controller/src/main/kotlin/de/solidblocks/cloud`.

- **P23 - Each status line of the activity log starts with "provisioner for"**
  (`EntityStatusService.kt:131`). A comment there says that the words are deliberate, because the
  status is the status of the provisioner and not of the thing.
  **Fix:** "provisioner status of <entity> changed from <old> to <new>". This keeps the meaning, and
  it uses the term of the glossary.
- **P24 - A first rollout logs "resource vm '…' is missing" and "resource … is tainted"** at the
  level info, with internal resource names
  (`../../blcks-api/src/main/kotlin/de/solidblocks/cloud/api/diff/ResourceDiff.kt:57-62`, which
  `BaseResourceGroupDiffJob.recordDiff` writes). The lines "will create …" and "parent resource … is
  missing" of `Provisioner.kt` go to the application log only. See also G1 in
  [glossary-conformance.md](glossary-conformance.md).
  **Fix:** write the lines of the diff to the application log only, and one activity line such as
  "creating the server".
- **P25 - A failure gives no reason, or a raw one.** A failed apply writes nothing
  (`Provisioner.kt:344-350`); a failed diff writes the raw exception
  (`BaseResourceGroupDiffJob.kt:100`); a failed takeout stores `e.message`, also for "no manager for
  service type" and "abandoned: no result after N minutes" (`TakeoutJob.kt`, `TakeoutService.kt`).
  **Fix:** "applying <entity> failed; Solidblocks tries again", "planning the changes of <entity>
  failed; Solidblocks tries again", and for a takeout "the takeout failed; create a new one". The
  cause goes to the application log only.
- **P26 - "not recorded as removed: " and the backup reasons**
  (`BaseResourceGroupDestroyJob.kt:144`, `PostgresqlFinalBackupCheck.kt`).
  **Fix:** "not removed yet: …"; in the reasons, "instance" and not "cluster", no "(code N)", and
  "cannot be reached" in place of the ssh detail.
- **P27 - Mixed shape of the activity log.**
  **Fix:** "X deleted" and "X created" everywhere (`PagesService.kt` "was removed"); a size with a
  unit (`ArtifactsController.kt:173`); "connect device 'x' removed" (`ConnectService.kt:168`).
- **P28 - The shape of the messages.** **Fix** for each:
  - ";" between the fact and the next step also in `EnvironmentService.kt:114` and `:401`.
  - The port in quotation marks in `JavaSpringService.kt:756`, as in `:790` and `:806`.
  - "JSON array" and "JSON object" in `ServiceFrontendConfiguration.kt`.
  - `ConnectService.kt:257` "has no machine yet" → "has no server yet; try again once it is up".
  - `DeploymentService.kt:241` "unknown server type" → "server type 'x' is unknown;
    `blcks-cli server-types list` names the types".
  - `JavaSpringService.kt:656` "spans lines" → "must be one line".
  - A refused delete of a deployment that another service links to
    (`DeploymentService.kt:453`) names the linking service but gives no next step → append
    "; delete the deployment of 'a' or remove its link first".
- **P29 - The German word for "committed" is wrong for PostgreSQL.** The transactions line uses the
  JVM entry "zugeteilt" (`PostgresqlStandaloneService.kt:461`); "rolled back" has no entry.
  **Fix:** own lines `transactionsCommitted` ("committed" / "festgeschrieben") and
  `transactionsRolledBack` ("rolled back" / "zurückgerollt").
- **P30 - Descriptions of the service types.** **Fix:**
  - `JavaSpringService.kt:133-135`: "The port the application listens on. A service has one port."
  - `:160-162`: end with "…so the metrics tab can draw it. The exporter answers only on the server."
  - `JavaSpringService.kt`: "HTTP", "ECS JSON", "Java virtual machine".
  - Periods at `PagesService.kt:81` and `PostgresqlStandaloneService.kt:206`, `:217`.
  - `PostgresqlStandaloneService.kt:142`: "How many days back a restore of this instance can go."
- **P31 - The provider descriptions of the seed differ**, and the tenant sees the provider names
  `aws-shared` and `hetzner-cloud-shared`.
  **Fix:** the same descriptions in the local, dev and prod seed of `../../mise.toml`
  ("AWS, eu-central-1", "Hetzner Cloud"). The seeds now write "AWS, eu-central-1" two times and "AWS"
  one time, and "Hetzner" three times. The server type picker already shows the description as the
  group title.

No PII was found in a message or in an activity log line.

