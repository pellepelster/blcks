# Release review findings

Open findings from the release review of 2026-09-18. The review looked at the
consistency of the user interface, at the wording and at the texts of everything
that a tenant sees. Remove an item when it is fixed.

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
