# Pre-release review

Open findings from the release review of 2026-09-18. The review looked at the
consistency of the user interface, at the wording and at the texts of everything
that a tenant sees. Remove an item when it is fixed. The section
[Details](#details) holds the lines and the suggested texts.

## How the review was done

- The English catalog `blcks-frontend/src/app/i18n/messages.en.ts` was read in
  full, against [GLOSSARY.md](GLOSSARY.md).
- The German catalog and the German markdown files were read in full, side by
  side with the English ones.
- The console templates were read against
  [architecture/FRONTEND.md](architecture/FRONTEND.md).
- The Keycloak login theme, the emails, the maintenance page, the pages for a
  signed-out visitor and the CLI were read.
- The texts that the controller sends to the console were read: API errors,
  activity log lines and service type configurations.
- The local console was opened with Playwright as the seeded account, in English,
  in German and at a phone width. About 70 screens were looked at. Nothing was
  submitted.

Not covered: the pages of the `pages` service type in a running state, a domain
view (the local account has no domain), the emails as a mail client shows them,
the help coverage of each tab, and the bodies of the `blcks-provisioner-*`
modules. No automated test was run, because no code changed.

## Decide before the release

- **The product has four names.** The console catalog says "Solidblocks" 18
  times. The shell header says `blcks::console`. The browser title, the welcome
  dialog and `welcome.en.md` say "blcks". The login page and the emails say
  "Solidblocks". The maintenance page says lowercase "solidblocks". The German
  welcome dialog says "Willkommen bei Solidblocks" where the English one says
  "Welcome to blcks" (`messages.de.ts:280`, `messages.en.ts:335`). Fix: select
  one product name, keep `blcks-cli` as the tool name, and change each place.
- **The landing page has no brand and no legal links.** `landing/` shows two
  cards and a flag. It shows no logo and no product name. No page in
  `blcks-frontend/src`, in the login theme or in the emails links to an imprint,
  a privacy notice or terms. The registration form collects an email address.
  A public product that is hosted in Germany needs these links.
- **The maintenance page makes a false statement on the sites of tenants.**
  `blcks-theme/error-pages/maintenance.html:184-187` says "we are down for
  scheduled maintenance and will be back shortly", below a `$ blcks status`
  command that does not exist. `CaddyProxyManager.kt:385-403` serves this page
  for each 502, 503 and 504, also on the own domain of a tenant and for a domain
  that has no deployment yet. A visitor of that site sees the blcks brand and a
  maintenance that is not scheduled. Fix: a neutral text, for example "This site
  is not available at the moment. Try again in a few minutes.", and no platform
  brand on the host of a tenant.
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
- **The login and the emails are English only, and their words are not the words
  of the console.** `blcks-keycloak-theme/src/login/i18n.ts:7-8` adds no language
  and no custom text. The realm has no internationalization block. Only
  `messages_en.properties` exists for the emails. Thus a German reader gets an
  English login, an English password reset and an English email. The page says
  "Sign in to your account", "Sign In" and "Forgot Password?", where the console
  says "Log in". The field says "Username", but the login is always the email
  address: the login with the account name `user1` failed in the review, and the
  login with `user1@blcks.local` worked. Fix: label the field "Email", use "Log
  in", and add German.
- **The texts of the backend are English only.** Each API error (about 120),
  each activity log line, the takeout error, the link variable groups, the
  connect port texts and the 16 chart titles reach a German reader in English,
  inside a German console. Each error already carries a `code`; the console can
  map that code to a catalog text.

## Console texts, English

- **Add, New and Create name the same action.** The buttons say "Add service",
  "Add environment", "Add domain" and "Add page", but "New deployment" and "New
  export". The service wizard says "Create a new service" and "Create service".
  The empty texts say "Create your first one." next to a button that says
  "Add ...". "No environments yet." has no such sentence. Fix: one verb for one
  action, and the empty text uses the word of the button.
- **Machine, server and computer.** The glossary says a machine of a tenant is a
  server. The catalog uses "machine" and "server" for the same thing in one
  sentence, for example `servers.list.subtitle`. `services.connect.devices.emptyText`
  uses "machine" for the computer of the tenant. Fix: "server" for the thing in
  the **Servers** list, "computer" for the device of the tenant.
- **The PostgreSQL service is called a database.** `postgresql.list` says "Your
  PostgreSQL databases" and "Could not load the PostgreSQL database." The
  glossary says that a database is one database in an instance, and the list
  heading says "PostgreSQL services". Fix: "PostgreSQL services".
- **`domains.delete.name` misleads.** "anyone can register it afterwards" reads
  like a domain registration, and `domains.add.help` says that blcks does not
  register domains. Fix: "The name becomes free again, and a different account
  can add it."
- **`services.delete.intro` can be read two ways.** "... or is being deleted,
  and its machines are destroyed" reads like a result. Fix: "You can delete a
  service only after each deployment of it is deleted and its servers are gone."
- **`postgresql.backups.repositoryProblem` names an operator.** A tenant has no
  operator. Fix: "Contact support."
- **The column headings of the backups are not clear.** `column.size` is
  "Database" and `column.repository` is "Stored". Fix: "Database size" and
  "Stored size".
- **An upload is a "Version".** `dynamicForm.artifact.generation` is "Version
  {generation}", next to the configuration version of the service. Fix: "Upload
  {generation}".
- **Internal words reach the tenant.** "reconcile run" in three help texts and
  "once each machine has been reconciled" in `devices.removeIntro`. "Provisioner
  status" is a deliberate term and has a glossary entry in the console; its text
  leaves out `waiting` and `ok`.
- **The glossary and the console do not agree on three words.** The glossary
  forbids "export", "credentials" and "rollout". The console has an **Exports**
  tab, "S3 credentials" and "at the end of the rollout". The glossary already
  says that the console shows an undeploy as "Delete". Fix: either add the same
  kind of note for "export", or change the console.
- **Small items.**
  - `healthValue` has "OK", "MISSING" and "MISMATCH" in capitals; each other
    value is lowercase.
  - "the last seven days" in the help and "the last 7 days" in the empty text.
  - "Search messages…" has an ellipsis and "Search packages" has none.
  - `register.submitting` is "Submitting…"; each other form names its action.
  - "Back to home" on the registration page and "Go to the start page" on the
    not-found page.
  - Quotation marks: `'example.com'`, `"{database}"` and backticks are all in use.
  - "This page has no environments." can mean the console page or the Pages
    service.
  - `domains.configuration.immutable` says "immutable"; each other place says
    "It cannot be changed later."
  - The spelling is British in "Unrecognised" and "enrols". Select one spelling.
  - `dynamicForm.noCustomControl` and `entityList.noSource` are messages for a
    developer.

## Console texts, German

The catalog has no missing key. It uses "Sie", the infinitive on buttons, „…“ and
`…` in each place.

- **`messages.de.ts:584` leaves out a warning.** The German text says that the
  domain can be added again. It does not say that the name becomes free for a
  different account.
- **`:853` calls the computer of the tenant a "Server".** Fix: "... registriert
  den Rechner, auf dem es läuft, als Gerät."
- **`:1084` has no `{version}`.** The next sentence then speaks of "die neue
  Version" and names none.
- **`:857` promises an immediate removal.** The German text leaves out "once each
  machine has been reconciled".
- **`:1092`, `:639` and `:1101-1107` leave out sentences:** the condition of the
  service delete, the next step of the backup problem, and one of the three
  paragraphs of the service view help.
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
  "Console", "Resource ID" and "Control" are English or have no hyphen. `:438`
  has no verb. `:257` uses "Level" for the severity and `:474` uses it for the
  log level.
- **The markdown files agree**, but for the product name and "erzeugen".

## Console consistency

- **The title of a view has three shapes.** The service view says "Java Spring
  service service1 version 1" and has no subtitle. The deployment view says
  "service1 v1" and has a subtitle. The server view says only the name.
- **The same tabs have a different order.** Service: Configuration, Endpoints,
  Connect, Logs, Metrics. Deployment: Logs, Metrics, Endpoints, Connect.
- **The deployment view always shows "Updated -".** The response has no
  `updated` field and the panel shows it by default
  (`deployment-view.html:26-32`). The environment view sets `[showUpdated]="false"`.
- **Only the service view keeps its header when the read fails.** The domain,
  environment, server and deployment views put the header and the tabs inside
  `blcks-request-state`.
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
- **The welcome dialog makes "Do not show again" its primary button.** Close is
  the usual action.
- **The language switch is a flag with no text.** It shows the flag of the
  language that it changes to, and the German console shows an EU flag for
  English.
- **Dates and numbers use the locale of the browser**, not the language that the
  tenant selected (`shared/local-date-time.pipe.ts:25`, `shared/format.ts:22`).
- **No route has a title.** Each browser tab says "blcks".
- **The width changes between pages.** `domain-view.html:1` and
  `java-spring-version.html:1` are `page`; the other view shells are
  `page page-full`. Thus the action bar moves between a service and its older
  version.
- **Rows of the key and value editors have no accessible name** after the first
  row (`key-value-editor.html:14,21`).
- **`providerType` is shown as the raw id**, and the environments and the servers
  have no delete action in the console. Make sure that the second one is a
  product decision.

The mutations, the delete dialogs, the row links, the `-` for an empty value and
the `serviceTypeLabel` pipe are consistent.

## Login, emails and error page

- **The CLI login speaks of a "device".** "Device Login" and "go back to your
  device". In the glossary a device is a connect device. Fix: "Log in to
  blcks-cli" and "go back to the terminal".
- **The consent page names the clients "blcks cli" and "blcks frontend"**, with
  Yes and No buttons.
- **The error page has no way forward.** "We are sorry..." shows a button only if
  the client has a base URL, and the Terraform configuration sets none. An
  activation link that is expired ends there.
- **The emails have no greeting, no sender, no support contact and no company
  details.** Only two emails are custom; the others use the Keycloak text.
- **The reset link is valid for 5 minutes**, which is the Keycloak default. The
  text says "will expire within". Fix: about one hour, and "The link is valid
  for {3}."
- **The console says "activation link" and the email says "finish your
  registration".**

## CLI

- **`blcks-cli/internal/cli/root.go:206` names the wrong binary:** "Run `blcks
  <command> --help`".
- **"tenant" is in the help of each command**, and `resolve.go:112` says "this
  tenant has none". The glossary says "account" for a text that the tenant reads.
- **The CLI says "sign in"**, the commands are `login` and `logout`, and the
  console says "Log in".
- **The help shows internal words and installations:** "an ansible run", "the
  roles are applied", "the controller gave", and the installations `test` and
  `local`.
- **A 401 on an upload exits with 1** and not with the documented 3
  (`internal/client/upload.go:103`).
- **Some errors give no next step**, and `client.go:62-66` prints the raw JSON of
  the response.
- **`connect` uses `--environment`** where the other commands use `--env-name`.
- **`blcks-cli/README.md` mixes tenant text and developer text.**

## Texts of the controller

- **The tenant has three names.** "an organization can have at most ..."
  (`EnvironmentService.kt:113`), "an existing organization"
  (`TenantService.kt:79`), and "the tenant's domains" (`PagesService.kt:154,183`).
  The console says "account".
- **A message shows a UUID where a name is known** (`JavaSpringService.kt:674`,
  `:685`, `:810`, `PagesService.kt:154,183`, `ServiceService.kt:248`).
- **A delete refusal does not name what has to go first.** The glossary requires
  it. "still has servers", "still has deployed services", "another service links
  to it" (`EnvironmentService.kt:404,409`, `ServerService.kt:442`,
  `ServiceService.kt:316,328`).
- **One action has three verbs.** The console says "Delete"; the messages say
  "undeploy", "destroy" and "delete".
- **Each status line of the activity log starts with "provisioner for"**
  (`EntityStatusService.kt:131`), and the line of the account says "tenant". The
  screen confirms it.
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
- **The wizard says "Java Spring Boot" and the editor says "Java Spring".**
- **The provider descriptions of the seed are not the same** in dev and prod, and
  the tenant sees the provider names `aws-shared` and `hetzner-cloud-shared`.

No PII was found in a message or in an activity log line.

## Documents that are behind the code

- `.claude/skills/local-dev/SKILL.md` says that the seed registers `tenant1`.
  `mise.toml:60` registers `user1`, and the login is the email address.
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
| server, machine | Server | `:853` uses it for the computer of the tenant |
| your computer | Rechner | `:831` and `:1135` are correct |
| connect device | Gerät | - |
| DNS record | Eintrag | - |
| endpoint | Endpunkt | - |
| link, to link | Link, verlinken | `:162` "Verbindung" |
| takeout, export | Export | - |
| secret, to rotate | Secret, rotieren | - |
| credentials | Zugangsdaten | `:438`, `:1129` "Anmeldedaten"; `:1076` "Secrets" |
| publish key | Publish-Key | `:758` "Secret Key" |
| artifact | Anwendungsarchiv | `wuphf.de.md:16` "Artefakt" |
| account | Konto | - |
| create | erstellen | "erzeugen" at `:228`, `:537`, `:555`, `:593`, `welcome.de.md:10`, tutorial headings |
| activity log | Protokoll | - |
| severity | Level | `:257`; `:474` uses "Level" for the log level |
| health | Verfügbarkeit | verfügbar, nicht verfügbar, nicht geprüft, unbekannt |
| status values | ruhend, in Arbeit, ausstehend, wartet auf Server, Fehler | `:194` explains them in English |
| window | Zeitfenster | `:690-717` "Zeitraum" |
| console | Console | `:340`; "Konsole" is German |

### German catalog: suggested texts

- `:584` - "Der Name wird wieder frei, und danach kann ihn ein anderes Konto
  hinzufügen. Fügen Sie die Domain erneut hinzu, um sie zurückzubekommen, sofern
  der Name noch frei ist."
- `:853` - "Noch keine Geräte. Das erste `blcks-cli connect` registriert den
  Rechner, auf dem es läuft, als Gerät." The template shows this text as plain
  text in the two languages, so the reader sees the backticks.
- `:1084` - "Die Secrets von {environment} wurden rotiert. Version {version}
  enthält sie."
- `:857` - add "Sobald jeder Server aktualisiert wurde, kann es sich nicht mehr
  mit Ihren Services verbinden."
- `:1092` - "Das entfernt den Service aus Ihrem Konto. Das ist nur möglich, wenn
  kein Deployment des Services mehr läuft oder gerade gelöscht wird und seine
  Server entfernt sind."
- `:639` - add the next step, for example "Wenden Sie sich an den Support."
- `:1101-1107` - the body has 2 paragraphs and the English body has 3. `:1106`
  says "Eine Website zeigt die Zugriffe" where the English text says "a website
  is published". The paragraph about the older version button is not there.
- `:42`, `:193` - "Provisioner-Status".
- `:443` - "Erreichen Sie den Server dieses Deployments von Ihrem eigenen
  Rechner aus mit blcks-cli."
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
- The deployment panel shows no version and no type. The panel has a `[version]`
  input.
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
- The finished state of the deploy and the rotate dialog makes Close a
  `btn-primary`; the welcome dialog makes Close a `btn-secondary`.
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
| `login.component.html:10` | Sign in to your account | Log in to your account |
| `login.component.html:173` | Sign In | Log in |
| `login.component.html:153` | Forgot Password? | Forgot your password? |
| `login.component.html:15` | New user? | No account yet? |
| `login.component.html:62` | Username | Email |
| `login-reset-password.component.html:7` | Forgot Your Password? | Reset your password |
| `login-reset-password.component.html:63` | Submit | Send the email |
| `login-reset-password.component.html:68` | « Back to Login | Back to log in |
| `login-update-password.component.html:6` | Update password | Set your password |
| `login-update-password.component.html:18` | New Password | New password |
| `login-update-password.component.html:97` | Sign out from other devices | Log out of other devices |
| `login-oauth2-device-verify-user-code.component.html:4,20` | Device Login; Enter the code provided by your device and click Submit | Log in to blcks-cli; Enter the code that blcks-cli shows. |
| `login-oauth-grant.component.html:5,8` | Grant Access to blcks cli; Do you grant these access privileges? | Allow blcks-cli to use your account? with Allow and Cancel |
| `error.component.html:6,17` | We are sorry...; « Back to Application | Something went wrong; Back to the console |
| `info.component.html:31,37` | » Click here to proceed | Continue |
| `login-verify-email.component.html:10-13` | Haven't received a verification code ...? | There is no code, only a link. Name the link. |

- `emailInstruction` says "Enter your username or email address"; it needs the
  same change as the field label. `KeycloakManager.kt:106` sets the email address
  as the username, and the realm does not set `registration_email_as_username`.
- `KcPage.ts` has no case for `register.ftl`, but `register.stories.ts` exists.
  If the registration of the realm is turned on, that page has no style.
- The login pages have no footer.

### Emails

- `messages_en.properties:10-11` - "complete the following step(s): {3}" shows
  the Keycloak labels "Update Password, Verify Email". Fix: "Your account is
  ready. Select the link below to confirm your email address and set your
  password."
- `:23-24` - "This link will expire within {3}". `actionTokenGeneratedByUserLifespan`
  is not set in Terraform, thus the default of 300 seconds applies.
- `html/template.ftl:23-26` has no greeting and no closing; the text variant is
  only the body. Fix: a closing line with the product name, a support address
  and the company details, in the two variants.
- The text mixes "weren''t" and "didn''t" with "did not".
- The html and the text variant agree in all other points.

### Maintenance page

- `maintenance.html:6`, `:171`, `:175` - lowercase "solidblocks" in the title,
  the alt text and the heading.
- `:184` - `$ blcks status`.
- The page is English only, and it has no link to a status page or to a contact.
- Caddy serves no other error page. A 403 (`CaddyProxyManager.kt:304`) and a 404
  have an empty body.

### CLI

- "tenant": `root.go:200`, `service.go:61,79`, `environment.go:41,55`,
  `domain.go:38,51`, `deployment.go:87,103`, `javaspring.go:48`,
  `resolve.go:112`, and the label of `auth whoami` in `auth.go:170`. Keep the
  JSON key `tenant`.
- "sign in": `auth.go:24,39,82`.
- Internal words: `connect.go:59` "which is an ansible run", `service.go:160`
  "the roles are applied", `connect.go:269-277` "the controller gave an
  unusable ...", `servertype.go:45-46` "grouped by nothing: the provider is a
  column".
- No next step: `auth/device.go:189` "the sign-in was denied" - add "run
  `blcks-cli auth login` again". `connect.go:251` "the server may be
  unreachable" - add "try again, or look at the status of the deployment in the
  console".
- The help writes "url", "json" and "wireguard"; the README writes "WireGuard".
  The ellipsis is `...` (`auth.go:82`, `connect.go:147`) and the console uses
  `…`. The commands say `deploy` and the help says "roll out".
- The messages are lowercase and have no period. This is consistent in the CLI.

### Texts of the controller

The paths are below `blcks-controller/src/main/kotlin/de/solidblocks/cloud`.

Suggested error texts:
- The limit: "an account can have at most N environments; delete one before you
  add another".
- A domain of a different account: "'<name>' is not one of the domains of this
  account".
- A refused delete of a deployment (`DeploymentService.kt:456-457`): "service
  'b' cannot be deleted from environment 'e' because service 'a' links to it.
  Delete the deployment of 'a' or remove the link first."
- A refused delete of an environment: "environment 'e' still has the servers
  'x', 'y'. Delete them first."
- A takeout that failed: a fixed text such as "The takeout failed. Ask for a new
  one.", with the cause in the application log only.

Where one action has three verbs:
- "undeploy": `DeploymentService.kt:256-257`, `:447`, `:451`,
  `TakeoutService.kt:139`.
- "destroy": `DeploymentService.kt:315`, `ServiceService.kt:325`,
  `ServerService.kt:438`, `EnvironmentService.kt:400`.

"export" and "take out" for a takeout: `DeploymentService.kt:451`,
`TakeoutService.kt:127`, `:139`, `:157`, `:327`, `TakeoutsController.kt:84`.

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
- `TenantEntity.logText()` is "tenant '<name>'"; `TenantService.kt:96` writes
  "account".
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

Checked and correct: the registration messages, "too many requests, try again
later", the takeout rate limit, and the server limit message of
`ServerService.kt:289-290`, which names the environment and the next step.
