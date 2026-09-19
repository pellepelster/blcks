# Pre-release review

Rechecked against the code on 2026-09-19. Fixed findings are removed. A finding that a developer
can fix without a product decision has a **Fix**. The findings that need a decision are in the
first section.

## Needs a decision

- **Phone width.** The side bar has a fixed width of 236 px and no media query, so the console does
  not work at a phone width. Decide: support phones (a side bar that collapses), or declare the
  console desktop only.
- **Backend texts are English only.** API errors, activity log lines, the takeout error, the link
  variable groups, the connect port texts, the chart titles and 10 of the 11 PostgreSQL metric lines
  reach a German reader in English. Decide: translate in the backend (it already receives
  `Accept-Language`), or map the error `code` and a message key to catalog texts in the console. Also
  decide whether this blocks the release.
- **Email footer.** The emails have no closing, no support address and no company details
  (`email/html/template.ftl`; the text variant is only the body). Email verification and email change
  still use the Keycloak text. Decide which support address and which company details to show.
- **No delete for environments and servers.** The console can delete services, deployments and
  domains, but not environments and servers. Confirm that this is intended.
- **Server type choice.** The deployment wizard shows server types as cards, the deploy dialog as a
  `<select>`. Decide on one.
- **Ellipsis in the CLI.** The CLI writes `...` (`auth.go:82`, `connect.go:147`), the console `…`.
  Plain ASCII in a terminal and the console's character are both defensible.
- **Resource ids in the activity log.** "user created (<resource id>)" (`TenantProvisioner.kt:40`)
  names the user by resource id so that no PII is written. A readable text needs a PII-safe choice.
- **Health of a DNS record.** The API field `health` of a DNS record holds OK, MISSING or MISMATCH,
  which are not health values of the glossary. The console shows them as a status already; renaming
  the field changes the API.
- **Solidblocks pages on the domains of a tenant.** Caddy serves the maintenance, 404 and 403 pages,
  with the Solidblocks brand and the support chat, also on the domains of a tenant. Decide whether a
  tenant domain gets a neutral page instead.

## Console

- **A status does not refresh.** `services/service-store.ts` and `deployments/deployment-store.ts`
  read one time with `loaded()`; the lists that show a status do not poll. A new deployment says
  `pending` until a reload, a delete says "deleting" with no end.
  **Fix:** `poll()` from `shared/load.ts` (about 10 s) in both stores, and `pollMs` on the lists that
  show a status.
- **The deploy dialog does not open what it made.** It links to `/deployments`.
  **Fix:** keep the `DeploymentResponse` of `createDeployment` in `service-deploy.ts` and link to
  `/deployments/{id}` with "Open deployment" / "Deployment öffnen".
- **The service wizard shows the type two times, and Back on step 1.** The backend title
  ("PostgreSQL") is the title and the type is the subtitle; Back is shown and disabled.
  **Fix:** title "Create {type} service" / "{type}-Service erstellen", `create.description` as the
  subtitle; `wizard-shell.html` renders Back only when it is not the first step.
- **The deployment view shows "Updated -".** The response has no `updated`.
  **Fix:** `[showUpdated]="false"` on the overview panel in `deployment-view.html`.
- **"Version" means two things.** The PostgreSQL list heads the PostgreSQL major version with
  `common.column.version`; the logs tab shows "1" where every other place shows "v1".
  **Fix:** a key `postgresqlVersion` ("PostgreSQL version" / "PostgreSQL-Version") for the list, and
  `'v' + line.version` in `deployment-logs.html`.
- **An explanation is only in a `title`.** The single export button (`pendingHint`), the environment
  chip of a service row (`service-environments-cell.ts`) and the health timestamp of the overview
  panel. FRONTEND.md forbids this.
  **Fix:** `pendingHint` as secondary text beside the button; a `visually-hidden` span in the chip;
  the health time as a small secondary line.
- **The configuration tab repeats a heading as a label** ("Ports" above "PORTS"), and an empty list of
  environment variables shows nothing where the rule is `-`.
  **Fix:** in `service-view.ts`, leave out the entry label when it equals the section title, and let
  `format()` return `-` for an object with no keys.
- **The language switch is a flag with no text**, and the German console shows an EU flag for
  English.
  **Fix:** `locale-switcher.html` shows the name of the other language as text: "Deutsch" /
  "English".
- **Dates and numbers use the locale of the browser.** `toLocaleString(undefined, …)` in
  `shared/local-date-time.pipe.ts`, `shared/format.ts`, `shared/charts/chart-config.ts` and
  `deployments/deployment-metrics/deployment-metrics.ts`.
  **Fix:** pass the locale of `Translations`.
- **Rows of the key and value editor have no accessible name** after the first row
  (`key-value-editor.html`).
  **Fix:** an `ariaLabel` input on `blcks-input`, with the key and value labels for each row.
- **`providerType` is shown as the raw id** (`server-list.html`, `server-view.html`,
  `environment-active-deployments-tab.html`).
  **Fix:** a catalog entry `common.providerType` ("Hetzner Cloud", "AWS", "libvirt") and a pipe, as
  for the service type.
- **Smaller items.**
  - `deployment-view.html`: the action group has no `aria-label`. **Fix:**
    `[attr.aria-label]="t().deployments.view.actions"`, "Deployment actions" / "Deployment-Aktionen".
  - `deployment-exports.html`: Download is a filled `btn-secondary`. **Fix:** `btn-outline-secondary`.
  - `deployment-logs.html`: Live is disabled after the first page with no reason. **Fix:** a hint
    "Live works on the first page only." / "Live funktioniert nur auf der ersten Seite."
  - The server view shows no environment. **Fix:** an overview field for `environment`, which
    `ServerResponse` already has. (Created and deployment need new response fields.)
  - The side bar shows "US" as the initials of "user1@…". **Fix:** initials from the part before
    "@", split on `.`, `_` and `-`.
  - `service-wizard.html`: the Cancel of the type chooser stands below the cards and goes to
    `/home`. **Fix:** move it into the page header and go back to `/services`.
  - `shared/name-add-form/name-add-form.ts`: the submit button stands on the left. **Fix:**
    `card-footer d-flex justify-content-end`, as in the wizard and the editor.
  - `service-rotate-secrets.html` shows `services.deploy.errorText`. **Fix:** a key
    `rotateSecrets.errorText`, "Could not load the environments." / "Die Environments konnten nicht
    geladen werden."
  - `service-delete.ts` always goes to `/services`. **Fix:** go to the list of the type,
    `['/services', type]`.
  - The service, domain and deployment delete dialogs write `alert alert-danger` by hand. **Fix:**
    `blcks-form-errors`, as the connect tab does.

## Console texts, English

- **`services.delete.intro` can be read two ways.**
  **Fix:** "This removes the service from your account. You can delete a service only after each
  deployment of it is deleted and its servers are gone." German: "Das entfernt den Service aus Ihrem
  Konto. Sie können einen Service erst löschen, wenn jedes Deployment davon gelöscht ist und seine
  Server entfernt sind."
- **An upload is called "Version".** `dynamicForm.artifact.generation` is "Version {generation}".
  **Fix:** "Upload {generation}" in both languages.
- **Small items.** **Fix** for each:
  - `healthValue` "OK", "MISSING", "MISMATCH" → "ok", "missing", "mismatch" (German "OK" → "ok").
  - `logs.emptyText` "the last 7 days" → "the last seven days" / "in den letzten sieben Tagen".
  - "Search messages…" → "Search messages", so it matches "Search packages".
  - `register.submitting` "Submitting…" → "Registering…" / "Wird registriert…".
  - `register.back` "Back to home" → "Go to the start page" / "Zur Startseite".
  - `postgresql.endpoints.describeGeneral` and `describeDatabase`: `"{database}"` → `'{database}'`,
    as the backend quotes names.
  - `pages.endpoints.emptyText` "This page has no environments." → "This Pages service has no
    environments." / "Dieser Pages-Service hat keine Environments."
  - British spelling: "Unrecognised" → "Unrecognized", "enrols" → "enrolls".
  - `dynamicForm.noCustomControl` and `entityList.noSource` are for a developer. → "This field cannot
    be shown." / "Dieses Feld kann nicht angezeigt werden." and "This list cannot be shown." / "Diese
    Liste kann nicht angezeigt werden."; the type goes to `console.error`.

## Console texts, German

The file is `blcks-frontend/src/app/i18n/messages.de.ts`.

- **`services.rotateSecrets.rotated` has no `{version}`.**
  **Fix:** "Die Secrets von {environment} wurden rotiert. Version {version} enthält sie."
- **The service view help has 2 of 3 paragraphs**, and says "Eine Website zeigt die Zugriffe".
  **Fix:** paragraph 2: "Die Tabs hängen vom Service-Typ ab: Eine Website wird veröffentlicht, eine
  PostgreSQL-Instanz hat Backups, ein Service auf eigenem Server hat Logs und einen Tunnel. Ein Tab,
  der ein Environment liest, lässt Sie es oben auswählen." Paragraph 3: "Die Schaltfläche Ältere
  Version öffnet die Seite der Version davor."
- **The provisioner status is explained in English** (`glossary.provisionerStatus.text`).
  **Fix:** "Was Solidblocks gerade tut: ruhend, wenn nichts zu tun ist, ausstehend oder in Arbeit,
  während es etwas ändert, Fehler, wenn eine Änderung fehlgeschlagen ist."
- **Words.** **Fix:** "Provisioner Status" → "Provisioner-Status" (column and glossary title);
  "Log Level" → "Log-Level"; "Object Storage" → "Objektspeicher"; "in der Console" → "in der
  Konsole"; "Resource ID" → "Ressourcen-ID"; the severity column "Level" → "Schweregrad", the log
  level stays "Level"; `postgresql.backups.deploying` "wird noch erstellt" → "wird noch ausgerollt";
  `domains.verify.title` "Status" → "Prüfung"; `services.connect.command` → "Befehl";
  `dynamicForm.entityList.loadFailed` → "Die Einträge für {label} konnten nicht geladen werden.";
  `tutorial/wuphf.de.md` "Artefakt hochladen" → "Anwendungsarchiv hochladen".
- **German adds what English does not say.**
  **Fix:** remove "wie z. B. Metriken und Logs" (glossary `serviceType`), "und kann diese direkt
  erreichen" (glossary `link`) and "Hugo-" in "Hugo-Site-Konfiguration".
- **German says "Jedes Deployment schreibt hierher"** where English says "Every reconcile run".
  **Fix:** "Jeder Abgleich schreibt hierher: …", in the deployment and the server activity log help.
- **"wird regelmäßig gescannt" and "scannt sich selbst"** describe the same thing two ways.
  **Fix:** "Der Server scannt sich selbst, nachdem er Updates installiert hat" in the SBOM help and
  the glossary.
- **About 28 texts are shorter than the English text.**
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
- **The German configuration texts leave out sentences** (`services.configuration`).
  **Fix:** add them:
  - artifact: "Ein Upload behält die vorherige Datei, damit ein Deployment darauf bleiben kann."
  - ports: "Ein Service hat einen Port."
  - environment: "Namen, die mit BLCKS_ beginnen, setzen Links, und JAVA_TOOL_OPTIONS setzen die
    JVM-Metriken."
  - databases: the maximum number of databases of an instance.
  - JVM metrics: the sentences after "Klassen".
  - `steps.instance.description`: "Erste Konfiguration der PostgreSQL-Instanz".

## Login and emails

- **The reset link is valid for 5 minutes**, the Keycloak default.
  **Fix:** `action_token_generated_by_user_lifespan = "1h"` on the realm in
  `environments/modules/blcks-keycloak/main.tf`.
- **The console says "activation link", the email says "finish your registration".**
  **Fix:** `register.mailPending`: "Registered {name} ({email}), but the email with the link to finish
  your registration could not be sent. Ask for it again below." / "{name} ({email}) wurde registriert,
  aber die E-Mail mit dem Link zum Abschließen der Registrierung konnte nicht gesendet werden. Fordern
  Sie die E-Mail unten erneut an." `register.resent`: "The email to finish your registration is on its
  way." / "Die E-Mail zum Abschließen der Registrierung ist unterwegs."
- **The reset page says "Submit".** `doSubmit` is shared with other pages.
  **Fix:** a key `resetPasswordSubmit`, "Send the email" / "E-Mail senden", in
  `blcks-keycloak-theme/src/login/i18n.ts`, used by `login-reset-password.component.html`.
- **The login pages have no footer.**
  **Fix:** an Imprint link to the console's `/imprint` in `src/login/Template.component.html`.
- **`KcPage.ts` has no case for `register.ftl`**, but `register.stories.ts` exists. The realm does not
  allow registration.
  **Fix:** delete `register.stories.ts`.

## CLI

- **The help shows internal words and installations.**
  **Fix:**
  - `connect.go:59` → "…is added as a peer on the server of the service, which takes a minute or so."
  - `service.go:160` → "The server is created and set up after that, so …"
  - `connect.go:270-278` → "got an invalid tunnel address from Solidblocks: …" (and the same for the
    peer address and the server key).
  - `servertype.go:45-46` → "Lists the server types this account can deploy onto, one row each, with
    the provider in a column."
  - Remove the `BLCKS_ENV=test` examples and the `test`/`local` list from the help.
- **Words in the help.**
  **Fix:** "URL", "JSON" and "WireGuard" in prose, `--format json` stays; "Read, roll out and reach"
  → "Read, deploy and reach" (`root.go:200`), and "Deploys the service into one environment" in the
  deploy help.
- **`blcks-cli/README.md` mixes account text and developer text.**
  **Fix:** move "Build", "Layout" and the `test`/`local` part of "Which blcks" to a developer section
  at the end, or to a file of their own.

## Texts of the controller

The paths are below `blcks-controller/src/main/kotlin/de/solidblocks/cloud`.

- **Each status line of the activity log starts with "provisioner for"** (`EntityStatusService.kt`).
  **Fix:** "status of <entity> changed from <old> to <new>".
- **A first rollout logs "will create vm '…'" and "parent resource … is missing"** at the level info,
  with internal resource names.
  **Fix:** write the planning lines to the application log only, and one activity line such as
  "creating the server".
- **A failure gives no reason, or a raw one.** A failed apply writes nothing
  (`Provisioner.kt:344-350`); a failed diff writes the raw exception
  (`BaseResourceGroupDiffJob.kt:100`); a failed takeout stores `e.message`, also for "no manager for
  service type" and "abandoned: no result after N minutes" (`TakeoutJob.kt`, `TakeoutService.kt`).
  **Fix:** "applying <entity> failed; Solidblocks tries again", "planning the changes of <entity>
  failed; Solidblocks tries again", and for a takeout "the takeout failed; create a new one". The
  cause goes to the application log only.
- **"not recorded as removed: " and the backup reasons** (`BaseResourceGroupDestroyJob.kt:144`,
  `PostgresqlFinalBackupCheck.kt`).
  **Fix:** "not removed yet: …"; in the reasons, "instance" and not "cluster", no "(code N)", and
  "cannot be reached" in place of the ssh detail.
- **Mixed shape of the activity log.**
  **Fix:** "X deleted" and "X created" everywhere (`PagesService.kt` "was removed"); a size with a
  unit (`ArtifactsController.kt:173`); "connect device 'x' removed" (`ConnectService.kt:168`).
- **The shape of the messages.** **Fix** for each:
  - ";" between the fact and the next step also in `EnvironmentService.kt:114` and `:401`.
  - The port in quotation marks in `JavaSpringService.kt:756`, as in `:790` and `:806`.
  - "JSON array" and "JSON object" in `ServiceFrontendConfiguration.kt`.
  - `ConnectService.kt:257` "has no machine yet" → "has no server yet; try again once it is up".
  - `DeploymentService.kt:241` "unknown server type" → "server type 'x' is unknown;
    `blcks-cli server-types list` names the types".
  - `JavaSpringService.kt:656` "spans lines" → "must be one line".
  - A refused delete of a deployment that another service links to
    (`DeploymentService.kt:456`) names the linking service but gives no next step → append
    "; delete the deployment of 'a' or remove its link first".
- **The German word for "committed" is wrong for PostgreSQL.** The transactions line uses the JVM
  entry "zugeteilt" (`PostgresqlStandaloneService.kt:461`); "rolled back" has no entry.
  **Fix:** own lines `transactionsCommitted` ("committed" / "festgeschrieben") and
  `transactionsRolledBack` ("rolled back" / "zurückgerollt").
- **Descriptions of the service types.** **Fix:**
  - `JavaSpringService.kt:134-135`: "The port the application listens on. A service has one port."
  - `:161-162`: end with "…so the metrics tab can draw it. The exporter answers only on the server."
  - `JavaSpringService.kt`: "HTTP", "ECS JSON", "Java virtual machine".
  - `PostgresqlStandaloneService.kt:170-171`: "Database users" and "Solidblocks always makes an admin
    user for each database."
  - Periods at `PagesService.kt:81` and `PostgresqlStandaloneService.kt:206`, `:217`.
  - `PostgresqlStandaloneService.kt:606`: no trailing spaces.
  - `:142`: "How many days back a restore of this instance can go."
- **The provider descriptions of the seed differ**, and the tenant sees the provider names
  `aws-shared` and `hetzner-cloud-shared`.
  **Fix:** the same descriptions in the dev and prod seed of `mise.toml` ("AWS, eu-central-1",
  "Hetzner Cloud"), and the server type picker shows the description as the group title.

No PII was found in a message or in an activity log line.

## Documents that are behind the code

- **`.claude/skills/frontend-review/SKILL.md`** has the stray line "Geben" and a description that is
  cut short.
  **Fix:** delete the line; description "Review the blcks Angular console for consistency with
  FRONTEND.md."
- **FRONTEND.md does not list `btn-outline-primary`**, which the add-row buttons and the server type
  picker use.
  **Fix:** a row in the button table: "`btn-outline-primary` | an add-row `+ Add` and an option tile
  of a picker".
- **`domains/domain-list-overview` and `servers/server-list-overview` are used nowhere.**
  **Fix:** delete both.
