# Pre-release review

## Decide before the release

- **The console does not work at a phone width.** The side bar has no media
  query and does not collapse. At 390 px it takes 235 px, the title breaks into
  one word for each line, and the action bar is cut after "Edit".
- **A status does not refresh.** `services/service-store.ts:36`,
  `deployments/deployment-store.ts:15` and each entity list read one time. Only
  the activity log uses `pollMs`. A tenant who makes a deployment lands on a view
  that says `pending` until the tenant loads the page again. A delete says
  "deleting" with no end. The deploy dialog closes and the "Deployed in" rows of
  the service view stay old. Fix: `poll()` in the view stores and in the lists
  that show a status, or a refresh when a dialog closes.
- **The texts of the backend are English only.** Each API error (about 120),
  each activity log line, the takeout error, the link variable groups, the
  connect port texts and the 16 chart titles reach a German reader in English,
  inside a German console. Each error already carries a `code`; the console can
  map that code to a catalog text.

## Console texts, English


- **`services.delete.intro` can be read two ways.** "... or is being deleted,
  and its machines are destroyed" reads like a result. Fix: "You can delete a
  service only after each deployment of it is deleted and its servers are gone."
- **An upload is a "Version".** `dynamicForm.artifact.generation` is "Version
  {generation}", next to the configuration version of the service. Fix: "Upload
  {generation}".
- **Internal words reach the tenant.** "reconcile run" in three help texts.
  "Provisioner status" is a deliberate term and has a glossary entry in the console; its text
  leaves out `waiting` and `ok`.
- **Small items.**
  - `healthValue` has "OK", "MISSING" and "MISMATCH" in capitals; each other
    value is lowercase.
  - "the last seven days" in the help and "the last 7 days" in the empty text.
  - "Search messages…" has an ellipsis and "Search packages" has none.
  - `register.submitting` is "Submitting…"; each other form names its action.
  - "Back to home" on the registration page and "Go to the start page" on the
    not-found page.
  - Quotation marks: `'example.com'` and `"{database}"` are both in use.
  - "This page has no environments." can mean the console page or the Pages
    service.
  - The spelling is British in "Unrecognised" and "enrols". Select one spelling.
  - `dynamicForm.noCustomControl` and `entityList.noSource` are messages for a
    developer.

## Console texts, German

The catalog has no missing key. It uses "Sie", the infinitive on buttons, „…“ and
`…` in each place.



- **`:1084` has no `{version}`.** The next sentence then speaks of "die neue
  Version" and names none.
- **`:1092` and `:1101-1107` leave out sentences:** the condition of the service
  delete, and one of the three paragraphs of the service view help.
- **`:194` explains the status values in English** ("idle, pending, working"),
  but the German console shows "ruhend", "ausstehend" and "in Arbeit".
- **`:907` is "Environment"** for the section of the environment variables. In
  German that word is only the platform term. Fix: "Umgebungsvariablen". The
  screen confirms this.
- **One English term has more than one German word.** "credentials" is
  "Zugangsdaten", "Anmeldedaten" and "Secrets". "create" is "erstellen" and
  "erzeugen". "window" is "Zeitfenster" and "Zeitraum".
- **About 25 help texts and subtitles are shorter than the English text.** Most
  of them drop "newest first". Two add a promise that the English text does not
  make (`:158`, `:162`).
- **Small items.** "Provisioner Status", "Log Level", "Object Storage",
  "Console", "Resource ID" and "Control" are English or have no hyphen. `:257` uses "Level" for the severity and `:474` uses it for the
  log level.
- **The markdown files agree**, but for "erzeugen".

## Console consistency


- **The deployment view always shows "Updated -".** The response has no
  `updated` field and the panel shows it by default
  (`deployment-view.html:26-32`). The environment view sets `[showUpdated]="false"`.
- **"Version" means two things.** The PostgreSQL list uses `common.column.version`
  for the PostgreSQL major version. Each other list uses it for the configuration
  version. The logs tab shows the version as "1", each other place as "v1".
- **An explanation is only in a `title`.** The environment chip of a service row
  (`service-environments-cell.ts:50`), the disabled export button
  (`deployment-exports.html:52-57`) and the health timestamp of the overview
  panel. FRONTEND.md forbids this.
- **A disabled button gives no reason.** Continue and Create in the deployment
  wizard, and Save in the service editor. The service wizard marks its fields
  when the tenant selects Continue.
- **The deploy dialog does not open what it made.** It links to the list of
  deployments. The deployment wizard opens the new deployment.
- **The service wizard shows the type two times.** The title and the subtitle
  are both "PostgreSQL". The Back button of step 1 is there and disabled.
- **The configuration tab repeats a heading as a label** ("Ports" above "PORTS"),
  and an empty list of environment variables shows nothing where the rule is `-`.
- **The export button is a second `btn-primary`** in a tab, next to Edit. The
  home page has three `btn-primary` buttons. The link form of a service is an
  inline card and not `blcks-modal`, and its confirm button stands before Cancel.

- **The language switch is a flag with no text.** It shows the flag of the
  language that it changes to, and the German console shows an EU flag for
  English.
- **Dates and numbers use the locale of the browser**, not the language that the
  tenant selected (`shared/local-date-time.pipe.ts:25`, `shared/format.ts:22`).
- **The width changes between pages.** `domain-view.html:1` and
  `java-spring-version.html:1` are `page`; the other view shells are
  `page page-full`. Thus the action bar moves between a service and its older
  version.
- **Rows of the key and value editors have no accessible name** after the first
  row (`key-value-editor.html:14,21`).
- **`providerType` is shown as the raw id**, and the environments and the servers
  have no delete action in the console. Make sure that the second one is a
  product decision.

## Login, emails and error page

- **The error page has no way forward.** "We are sorry..." shows a button only if
  the client has a base URL, and the Terraform configuration sets none. An
  activation link that is expired ends there.
- **The emails have no closing, no support contact and no company details.**
  Three emails are custom; email verification and email change use the Keycloak
  text.
- **The reset link is valid for 5 minutes**, which is the Keycloak default. Fix:
  about one hour.
- **The console says "activation link" and the email says "finish your
  registration".**

## CLI

- **The help shows internal words and installations:** "an ansible run", "the
  roles are applied", "the controller gave", and the installations `test` and
  `local`.


- **`blcks-cli/README.md` mixes tenant text and developer text.**

## Texts of the controller

- **Each status line of the activity log starts with "provisioner for"**
  (`EntityStatusService.kt:131`). The screen confirms it.
- **A usual first rollout logs "resource vm '...' is missing"** at the level
  info. The line reads like an error, and it holds resource ids. The scope
  column shows a resource id for a deployment and a name for a server.
- **An apply that fails writes no reason to the activity log**
  (`Provisioner.kt:344-350`). A diff that fails writes the raw exception text
  (`BaseResourceGroupDiffJob.kt:100`). A takeout that fails stores the exception
  message, and the console shows it (`TakeoutJob.kt:81`).
- **Words of the provisioner reach the tenant:** "tainted", "resource group" for
  the provisioner resource group, "<known after apply>".
- **The German word for "committed" is wrong for PostgreSQL.** The metric line
  "committed" of the transactions uses the catalog entry that was made for JVM
  memory, "zugeteilt" (`PostgresqlStandaloneService.kt:461`).
- **A description holds a plan or an internal detail:** "exactly one for now; the
  list is what a service ... will grow into" (`JavaSpringService.kt:134-135`),
  "where only the shipper reads it" (`:161-162`).
- **The shape of the messages is mixed:** three wordings for a required field, a
  regex in `NameValidators.kt:44`, "dashes" and "hyphens", "user" where the
  glossary says "database user", and the raw key `backupRetentionDays`.
- **The provider descriptions of the seed are not the same** in dev and prod, and
  the tenant sees the provider names `aws-shared` and `hetzner-cloud-shared`.

No PII was found in a message or in an activity log line.

## Documents that are behind the code

- `.claude/skills/frontend-review/SKILL.md` has the stray line "Geben" and a
  description that is cut short.
- FRONTEND.md does not list `btn-outline-primary`, which each add-row button
  uses. It says that nothing stands beside the submit button of a create page,
  and it names a footer cancel of the editor. It says one `btn-primary` for each
  screen, and the home page has three.
- `domains/domain-list-overview` and `servers/server-list-overview` are used
  nowhere.

## Details

The sections above give each finding one time. This section holds the details
that a fix needs: the lines, the present text and the suggested text.

### German catalog: term table

| English | German | Where it differs |
| --- | --- | --- |
| service, service type | Service, Service-Typ | - |
| deployment | Deployment | - |
| to deploy | ausrollen | `:637` "wird noch erstellt" |
| environment | Environment | `:907` uses it for the environment variables |
| your computer | Rechner | `:831` and `:1135` are correct |
| connect device | Gerät | - |
| DNS record | Eintrag | - |
| endpoint | Endpunkt | - |
| link, to link | Link, verlinken | `:162` "Verbindung" |
| secret, to rotate | Secret, rotieren | - |
| credentials | Zugangsdaten | `:438`, `:1129` "Anmeldedaten"; `:1076` "Secrets" |
| publish key | Publish-Key | `:758` "Secret Key" |
| artifact | Anwendungsarchiv | `wuphf.de.md:16` "Artefakt" |
| account | Konto | - |
| create | erstellen | "erzeugen" at `:228`, `:537`, `:555`, `:593` |
| activity log | Protokoll | - |
| severity | Level | `:257`; `:474` uses "Level" for the log level |
| health | Verfügbarkeit | verfügbar, nicht verfügbar, nicht geprüft, unbekannt |
| status values | ruhend, in Arbeit, ausstehend, wartet auf Server, Fehler | `:194` explains them in English |
| window | Zeitfenster | `:690-717` "Zeitraum" |
| console | Console | `:340`; "Konsole" is German |

### German catalog: suggested texts

- `:1084` - "Die Secrets von {environment} wurden rotiert. Version {version}
  enthält sie."
- `:1092` - "Das entfernt den Service aus Ihrem Konto. Das ist nur möglich, wenn
  kein Deployment des Services mehr läuft oder gerade gelöscht wird und seine
  Server entfernt sind."
- `:1101-1107` - the body has 2 paragraphs and the English body has 3. `:1106`
  says "Eine Website zeigt die Zugriffe" where the English text says "a website
  is published". The paragraph about the older version button is not there.
- `:42`, `:193` - "Provisioner-Status".
- `:592` - the title "Status" where the English title is "Verification" and the
  tab is "Prüfen". Fix: "Prüfung".
- `:833` - "Führen Sie diesen Befehl aus" is long for the title of a terminal
  bar. Fix: "Befehl".
- `:1209` - "{label} konnten nicht ..." is wrong for a label in the singular.
- `:929` "Log-Level", `:968` "Objektspeicher", `:1191` "Steuerelement", `:325`
  "Ressourcen-ID", `:257` "Schweregrad".

### German catalog: lines that are shorter than the English text

- "newest first" is not there: `:253`, `:268`, `:272`, `:275`, `:460`, `:806`,
  `:1173`.
- A sentence or a clause is not there: `:253`, `:286`, `:297`, `:320`, `:355`,
  `:397`, `:415`, `:431`, `:486`, `:531`, `:537`, `:548`, `:869`, `:1135-1137`,
  `:1145`, `:1153`, `:1158`, `:1174`, `:1180`, `:1184`, `:190`, `:799-801`.
- `:801` says "wird regelmäßig gescannt" and `:190` says "scannt sich selbst".
- German adds what English does not say: `:158` "wie z. B. Metriken und Logs",
  `:162` "und kann diese direkt erreichen", `:417` "Hugo-".
- `:462` says "Jedes Deployment schreibt hierher" where the English text says
  "Every reconcile run".
- The German configuration texts leave out sentences: `:913` (the previous
  upload), `:939` (the reserved names `BLCKS_*` and `JAVA_TOOL_OPTIONS`), `:976`
  (the maximum number of databases), `:917`, and `:956` says "Version der
  PostgreSQL-Instanz" where the English text says "Initial configuration".

### Console: more findings with a low priority

Buttons:
- `deployments/deployment-view/deployment-view.html:20` has `role="group"` and no
  `aria-label`.
- `deployment-exports.html:116` - Download is a filled `btn-secondary` outside a
  dialog.
- The add-row buttons stand at the top right in `list-option.html:3-10` and at
  the bottom left in `key-value-editor.html:40` and
  `typed-key-value-editor.html:80`. `service-link-select.html:137` says "+ Add"
  and the others say "Add".
- `typed-key-value-editor.html:84` and `service-link-select.html:139` disable
  Add and give no reason. `list-option.html:15` gives the reason.
- Only Edit has a glyph (`✎`). Delete, Deploy, Refresh and "Current version"
  have none.
- `deployment-logs.html:25` disables the Live switch after the first page and
  gives no reason.

Lists and views:
- `environment-list.html` has no paginator, because the backend does not page
  this list.
- The home page shows three of the five overview lists. The domain and the
  server overview are not used.
- The server view shows no created time, no environment and no deployment. The
  domain view shows Created and Updated, the environment view shows Created.
- The deployment panel shows no type.
- On the home page an environment says `ok` and a deployment says `idle` for the
  same quiet state. The glossary wants this, but the two words stand one below
  the other.
- The side bar cuts the email address of the user, and the initials are "US".

Create pages and dialogs:
- `service-wizard.html:35` puts the Cancel of the type chooser below the cards
  and not in the page header. It goes to `/home`, also for a reader who came
  from `/services`.
- `name-add-form.ts:72-76` puts the submit button on the left. The wizard and
  the editor put it on the right.
- The step heading is `h2.h6` in the deployment wizard and `h3.h5` in the service
  wizard.
- The server type is a card picker in the deployment wizard and a `<select>` in
  the deploy dialog.
- `service-rotate-secrets.html:29` shows `services.deploy.errorText` for its own
  read.
- `service-delete.ts:66` always goes to `/services`, also from the list of one
  service type.
- The delete dialogs write their alerts by hand; the connect tab uses
  `blcks-form-errors`.

Layout:
- `domain-verify.ts:32-35` - the `<th>` cells have no `scope="col"` and no
  `label-mono`, and the table is in a `card-body` and not in a
  `card overflow-hidden`.
- A section title is `fs-6 fw-semibold` in `service-view.html:19` and a `legend`
  with regular weight in `config-container.html:4`.
- Below one view the tabs change between `page` and `page page-full`.
- The not-found page has no shell and no logo, and its text is on the left. The
  landing page puts its cards in the centre.
- ` logo` is a literal in the alt text of `service-wizard.html:21` and
  `server-type-picker.html:9`. `vCPU` is a literal in
  `server-type-picker.html:28` and `service-deploy.ts:261`.
- `src/index.html` has no meta description.

### Login pages: present text and suggested text

Each present text is a Keycloak default.

| File in `blcks-keycloak-theme/src/login/pages` | Present | Suggested |
| --- | --- | --- |
| `login-reset-password.component.html:63` | Submit | Send the email |

- `KcPage.ts` has no case for `register.ftl`, but `register.stories.ts` exists.
  If the registration of the realm is turned on, that page has no style.
- The login pages have no footer.

### Emails

- `actionTokenGeneratedByUserLifespan` is not set in Terraform, thus the default
  of 300 seconds applies.
- `html/template.ftl` has no closing; the text variant is only the body. Fix: a closing line with the product name, a support address
  and the company details, in the two variants.
- The html and the text variant agree in all other points.

### Maintenance page

- The page is English only, and it has no link to a status page or to a contact.
- Caddy serves no other error page. A 403 (`CaddyProxyManager.kt:304`) and a 404
  have an empty body.

### CLI

- Internal words: `connect.go:59` "which is an ansible run", `service.go:160`
  "the roles are applied", `connect.go:269-277` "the controller gave an
  unusable ...", `servertype.go:45-46` "grouped by nothing: the provider is a
  column".
- The help writes "url", "json" and "wireguard"; the README writes "WireGuard".
  The ellipsis is `...` (`auth.go:82`, `connect.go:147`) and the console uses
  `…`. The commands say `deploy` and the help says "roll out".
- The messages are lowercase and have no period. This is consistent in the CLI.

### Texts of the controller

The paths are below `blcks-controller/src/main/kotlin/de/solidblocks/cloud`.

Suggested error texts:
- A refused delete of a deployment (`DeploymentService.kt:456-457`): "service
  'b' cannot be deleted from environment 'e' because service 'a' links to it.
  Delete the deployment of 'a' or remove the link first."
- A takeout that failed: a fixed text such as "The takeout failed. Ask for a new
  one.", with the cause in the application log only.

Technical text that reaches the tenant: `TakeoutJob.kt:57` (a deployment UUID),
`:61` "no manager for service type", `TakeoutService.kt:319` "abandoned: no
result after N minutes", `NameValidators.kt:44` (a regex; `:24` has the words
that fit).

The shape of the messages. Each message starts lowercase and has no period; keep
this as the rule and fix the exceptions:
- A required field: "'x' must be set" (`Validator.kt:103`), "'x' is required"
  (`ServiceFrontendConfiguration.kt:61`), "x is required"
  (`ApiExceptionHandler.kt:98`), "password must not be blank".
- The mark between the fact and the next step is ";" at
  `DeploymentService.kt:257` and "," at `EnvironmentService.kt:114`, `:400`.
- `JavaSpringService.kt:781` puts a port in quotation marks; `:747` and `:769`
  do not.
- The messages show "json array" and "json object"
  (`ServiceFrontendConfiguration.kt:330-516`).
- `PostgresqlStandaloneService.kt:155`, `:338` say "user"; `:1009` says "dashes".
- `ConnectService.kt:257` says "has no machine yet". `DeploymentService.kt:241`
  says "unknown server type" without the value. `JavaSpringService.kt:656` says
  "spans lines".

Activity log:
- Also with "provisioner" or "controller": `InterruptedRunReset.kt:97`,
  `BaseEntityJob.kt:256,262,272`, `ServerService.kt:519`,
  `EnvironmentService.kt:447`, `DeploymentService.kt:547`.
- Suggested: "status of server 'x' changed from pending to working", "was
  working when blcks restarted; its status is set to pending", "cannot be
  removed automatically and stays behind: ...".
- Words of the provisioner in `Provisioner.kt`: `:119` "planning changes for
  resource group X", `:151` "has breaking changes and needs to be re-created",
  `:160` "parent resource ... is missing", `:167` "is tainted", `:217` "manual
  intervention might be needed".
- `BaseResourceGroupDestroyJob.kt:144` writes "not recorded as removed: " and a
  reason that starts with "it" (`PostgresqlFinalBackupCheck.kt:54-154`). The
  reasons say "cluster" where the glossary says "instance", and they show
  "(code N)" and ssh.
- Resource ids: "user created (<resource id>)" (`TenantProvisioner.kt:40`) and
  the "waits for ..." lines.
- Mixed shape: "X created" and "delete requested for X"; `PagesService.kt:305-320`
  writes "was removed" where the other lines write "deleted";
  `ArtifactsController.kt:173` gives the size in bytes; `ConnectService.kt:168`
  "device 'x' connection removed".

Service type configuration:
- No catalog entry, thus English in the German console: the link variable
  groups "Connection", "Superuser" and "Database 'x'" with their descriptions,
  the connect ports, the chart titles, 10 of the 11 PostgreSQL metric lines, and
  the messages of `identifierValidator`.
- `PostgresqlStandaloneService.kt:170-171` - the title "Users" and "A
  per-database user is always automatically created." Fix: "Database users" and
  "blcks always makes an admin user for each database."
- The descriptions write "http", "ECS json" and "java virtual machine".
  `PagesService.kt:81` and `PostgresqlStandaloneService.kt:206`, `:217` have no
  period. `:606` ends with spaces. `:142` "may reach in days".
- The `health` of a DNS record is OK, MISSING or MISMATCH and not a health value
  of the glossary.

