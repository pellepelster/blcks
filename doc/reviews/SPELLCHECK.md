# Spell and grammar check

Open findings of the spell and grammar check of the user-visible texts. The English console catalog
(`messages.en.ts`) and the CLI help texts (`blcks-cli/internal/texts/texts.go`) are fixed; what is
listed here is still open. Line numbers are as of 2026-09-23. **Fix:** is a proposal, not applied.

## Needs a decision

- **Product name.** Help texts and errors say "Solidblocks" (`texts.go`, `connect.go:254/258/262`),
  while the README and the product say "blcks". The console says "Solidblocks" too.
  **Fix:** pick one name for the CLI, the console and the controller. The three `connect.go`
  errors can drop the name either way: "got an invalid tunnel address from the server: %q: %w"
  (the same for the peer address and the server key).
- **Account or tenant.** `auth whoami` labels the field "account" (`texts.go` `Account`), but the
  JSON key is `tenant` (`auth.go:146`, `README.md:100`).
  **Fix:** keep "account" for people and rename the JSON key to `account`. The key is part of the
  `--format json` output, so this breaks scripts that read `.tenant`; the alternative is to keep
  the key and accept the mismatch.
- **WireGuard capitalization.** "wireguard" in `blcks-cli/internal/config/config.go:71`,
  `internal/tunnel/tunnel.go:100/105/201` and the controller's `ConnectService.kt:192/281`,
  `ConnectController.kt:68`; "WireGuard" in `connect.go:348`.
  **Fix:** "WireGuard" in every user-visible text ("does not hold a WireGuard key", "configuring
  the WireGuard device", …); identifiers and package names stay lowercase.
- **Comma splices in errors.** Used on purpose throughout the controller and the CLI ("too many
  requests, try again later"). Keep, or switch to a semicolon, "so" or "because".
  **Fix:** a semicolon. It keeps the short form and the lowercase start of Go and API errors: "too
  many requests; try again later". The items below that are comma splices follow this decision.

## Console, German (`blcks-frontend/src/app/i18n/messages.de.ts`)

### Errors

- `:1262` - "Mindestens {count} müssen in der Liste sein" reads "Mindestens 1 müssen" for
  `minItems` 1.
  **Fix:** make `dynamicForm.belowMinItems` a `plural()` in both catalogs and format it with
  `translations.plural(…, minItems)` in `list-option.ts:88`.
  de: `one` "Die Liste braucht mindestens einen Eintrag, bevor gespeichert werden kann.", `other`
  "Die Liste braucht mindestens {count} Einträge, bevor gespeichert werden kann."
  en: `one` "Add at least one entry before this can be saved.", `other` "Add at least {count}
  entries before this can be saved."
- `:1277` - "{label} konnten nicht geladen werden." - plural verb, the label may be singular.
  **Fix:** "Die Einträge für {label} konnten nicht geladen werden." (as the English text)
- `:205` - the glossary names "pending", "working", "error", the German UI shows "ausstehend",
  "in Arbeit", "Fehler" (`:104-109`).
  **Fix:** "Was Solidblocks gerade tut: idle, wenn nichts zu tun ist, ausstehend oder in Arbeit,
  während es etwas ändert, Fehler, wenn eine Änderung fehlgeschlagen ist."
- `:587` - `OK` → `ok`, as the UI shows it (`:141`).
  **Fix:** "Ein Eintrag ist ok, wenn er übereinstimmt, fehlt, wenn es keinen gibt, und abweichend,
  wenn er woandershin zeigt." (also drops the backticks, see below)

### Style / consistency

- `:801`, `:802`, `:1144` - "deployen" breaks the catalog's own rule "To deploy is `ausrollen`"
  (header `:12`). All three mean publishing with `hugo deploy`, for which `:440` already says
  "veröffentlichen".
  **Fix:** `:801` "…, um die Page mit hugo deploy zu veröffentlichen:"; `:802` "und
  veröffentlichen Sie dann mit den Deployment-Anmeldedaten der Page:"; `:1144` "…, bevor Sie
  erneut veröffentlichen."
- `:345` - "Resource ID".
  **Fix:** "Ressourcen-ID"
- `:412` - "Das entfernt den Service aus dem Environment und entfernt den Server".
  **Fix:** "Das entfernt den Service aus dem Environment und löscht den Server, auf dem er läuft."
- `:616`, `:1158` - "Entfernt die Domain …" / "Entfernt den Service …" are fragments; `:412` and
  `:905` say "Das entfernt …".
  **Fix:** "Das entfernt die Domain aus Ihrem Konto. …"; "Das entfernt den Service aus Ihrem
  Konto. …"
- `:1213` - "zeigt die Logs … und zeigt neue Zeilen an".
  **Fix:** "Der Tab zeigt die Logs der letzten sieben Tage und lädt neue Zeilen automatisch nach."
- `:467`, `:879`, `:1203` - trailing ", mit blcks-cli.".
  **Fix:** "Verbinden Sie sich mit blcks-cli von Ihrem lokalen Rechner aus mit dem Server dieses
  Deployments." (`:879` "… mit diesem Service.", `:1203` "… mit dem Server dieses Services.")
- `:232` - "jederzeit" and "wann immer" are redundant.
  **Fix:** "Nehmen Sie alles mit und gehen Sie, wann immer Sie wollen."
- `:949` - `create.description` ends with a period, its siblings (`:937`, `:999`, `:1047`,
  `:1058`) do not.
  **Fix:** "Ihre JVM-Services, zugeschnitten auf Spring-Boot-Anwendungen"
- `:961` - "Das Jar".
  **Fix:** "Das JAR oder die Distribution, die dieser Service ausführt."
- `:440`, `:587`, `:1190` - backticks around `hugo deploy` / values, the English texts have none.
  **Fix:** drop the backticks: "… und veröffentlichen Sie mit hugo deploy, …" (`:587` see above)
- `:185` - "Es bewahrt …" - "Es" does not refer back to "Service".
  **Fix:** "… Das Service-Environment bewahrt, was über Deployments hinweg gleich bleibt: …"
- `:315` - page subtitle without a period (fixed in English).
  **Fix:** "Das Kommandozeilenwerkzeug für Solidblocks."
- `:232`, `:526`, `:982`, `:1260` - " - " used as a dash.
  **Fix:** " – " in all four, as in the English catalog.

## CLI, outside the help texts

### Errors

- `blcks-cli/README.md:225` - "linux", "windows".
  **Fix:** "for Linux, macOS and Windows, the Windows ones with a `.exe` extension."

### Style / consistency

- `internal/cli/javaspring.go:127` - "service %s now runs generation %d" contradicts the
  upload-artifact help, the archive only rolls out on the next `services deploy`.
  **Fix:** "service %s now uses generation %d; run `blcks-cli services deploy` to roll it out"
- `internal/cli/deployment.go:295` - "service %q runs nothing in the environment with %s".
  **Fix:** "service %q has no active deployment in the environment with %s"
- `internal/cli/resolve.go:112` - "no %s with %s, and this account has none".
  **Fix:** "no %s with %s; this account has none yet"
- `internal/cli/auth.go:119` - "… and expires on its own".
  **Fix:** "the session could not be ended at the login service and will expire on its own: %v"
- `internal/cli/javaspring.go:181` - "its answer could not be read".
  **Fix:** "the upload was stored, but its response could not be read: %w"
- `internal/environment/environment.go:77` - "no environment %q" for a bad `BLCKS_ENV`, although
  "environment" is the word the code avoids for installations.
  **Fix:** "unknown %s %q, use one of: %s" with `Variable`, so it reads "unknown BLCKS_ENV
  \"staging\", use one of: …"
- `internal/auth/device.go:189` - semicolon before "run `blcks-cli auth login`", the other auth
  errors (`device.go:168/187`, `root.go:144/156`) use a comma.
  **Fix:** follows the comma-splice decision: with a semicolon, change the four comma ones;
  otherwise "the login was denied, run `blcks-cli auth login` to try again".
- `README.md:3` - sentence fragment; `README.md:234` - comma splice.
  **Fix:** "`blcks-cli` is the blcks CLI. It reads …"; "the generated API client (regenerated, do
  not edit)"

## Admin CLI (`blcks-admin-cli/src/main/kotlin/de/solidblocks/cloud/admin/cli/`)

### Errors

- `tenant/TenantDeleteCommand.kt:14`, `:23` - "the delete of a tenant" / "delete requested".
  **Fix:** "Request the deletion of a tenant. …"; "deletion requested for tenant '$name'"
- `tenant/TenantDeleteCommand.kt:15` - missing final period.
  **Fix:** "… including the Keycloak users and group." (one-sentence helps keep no period)
- `domain/DomainVerifyCommand.kt:14-15` - missing "as", awkward last clause, no final period.
  **Fix:** "Mark a tenant's domain as verified without its TXT record, for a domain the tenant is
  known to control. Refused when another tenant has already verified the domain."

### Style / consistency

- `AuthCommands.kt:33-36` capitalized ("Open …", "Verification code: …", "Waiting for
  approval..."), `:49`, `:58`, `:69` and all other command output lowercase.
  **Fix:** lowercase: "open … to approve the login", "verification code: …", "waiting for
  approval..."
- `AuthCommands.kt:79` - "keycloak".
  **Fix:** "could not reach Keycloak: …"
- `provider/ProviderCreateAwsCommand.kt:14` - "aws".
  **Fix:** "Create an AWS provider together with its account credentials"
- `servertype/ServerTypeGetCommand.kt:18`, `ServerTypeListCommand.kt:13` print "2cpu 4096MB",
  `ServerTypeCreateCommand.kt:40` prints "2 cpus, 4096 MB".
  **Fix:** "vCPUs" and a space before each unit everywhere: get/list "2 vCPUs  4096 MB  40 GB
  ssd" (keeping the two-space column separators), create "(provider …, 2 vCPUs, 4096 MB, 40 GB
  ssd)".

## Controller (`blcks-controller/src/main/kotlin/de/solidblocks/cloud/`)

### Errors

- `controller/service/ServiceTypeAvailability.kt:11` - "selected service not available for new
  accounts".
  **Fix:** "the selected service type is not available for new accounts"
- `backend/deployment/DeploymentService.kt:414` - "retry once it finished".
  **Fix:** "retry once it has finished"
- `controller/service/model/ServiceFrontendConfiguration.kt:467` - with `entity = "domains"`
  (`PagesService.kt:69`) it reads "entry 1 must name a domains entry". `entity` is the plural
  collection the console loads from, so it cannot become singular.
  **Fix:** "entry ${index + 1} must name one of the $entity" ("… one of the domains")
- `controller/services/javaspring/JavaSpringService.kt:160` - "java virtual machine".
  **Fix:** "Export what the Java virtual machine is doing – heap, …"

### Style / consistency

- Acronyms in lowercase.
  **Fix:** "HTTP" in `JavaSpringService.kt:129` ("… only an HTTP port can be one.") and `:790`
  ("… is not HTTP, so it cannot be public"); "JSON" in `JavaSpringService.kt:146` ("as ECS
  JSON") and in the eight "must be a json array/object" messages in
  `ServiceFrontendConfiguration.kt` (`:335`, `:340`, `:383`, `:411`, `:454`, `:462`, `:515`,
  `:520`); "API token" in `HetznerCloudProviderController.kt:38`.
- Service type names: "java-spring services" (`JavaSpringController.kt:64`) vs "Java Spring
  service" (`:129`, `:147`); "pages services" (`PagesController.kt:69`).
  **Fix:** "A page of the tenant's Java Spring services"; "A page of the tenant's Pages services"
- `JavaSpringService.kt:195` - the only wizard description ending with a period.
  **Fix:** "Your JVM services, tailored to Spring Boot applications"
- Validation messages built three ways: `NameValidators.kt:25` (no subject),
  `PostgresqlStandaloneService.kt:1009` (descriptive, not a rule), `Validator.kt:81` (names the
  label); `RegistrationService.kt:242` quotes the field, `:248`, `:252` do not.
  **Fix:** the console shows these next to the field, so "must …" without a subject:
  `PostgresqlStandaloneService.kt:1009` "must start with a lowercase letter and contain only
  lowercase letters, digits, underscores or hyphens"; `Validator.kt:81` "must be at least $min
  characters"; `RegistrationService.kt:242` "is required", `:248` "must have at least
  $MIN_PASSWORD_LENGTH characters", `:252` "must not be the email". Keep the subject only where a
  message is shown away from its field.
- Awkward phrasing:
  - `JavaSpringService.kt:186` - **Fix:** "Services whose connection details are passed to this
    application as environment variables."
  - `JavaSpringService.kt:135` - **Fix:** "The port the application listens on. A service
    declares exactly one for now; the list leaves room for more."
  - `PostgresqlStandaloneService.kt:142` - **Fix:** "How many days back a restore of this
    instance can reach."
  - `TakeoutsController.kt:84` - **Fix:** "name the service or the deployment to create a
    takeout for"
  - `TakeoutService.kt:127` - **Fix:** "… is superseded or deleted, so there is nothing to take
    out"; `:327` - **Fix:** "takeout for service '…' was aborted because it produced no result"
  - "left behind, no provisioner destroys them" (`DeploymentService.kt:546`,
    `ServerService.kt:521`, `EnvironmentService.kt:450`) - **Fix:** "left behind because no
    provisioner destroys them: …"
  - `TenantService.kt:139` - **Fix:** "purging … failed; its data has already been removed,
    retry the deletion"
  - `DeploymentsController.kt:126` - **Fix:** "Both since and until given, or a page or page size
    out of range"
  - `PostgresqlStandaloneServiceConfig.kt:28-29` - **Fix:** "… days, but was
    $backupRetentionDays"
- `controller/provisioner/Provisioner.kt:147` - **Fix:** "$resource is up to date"
- `blcks-model/…/connect/ConnectDevicesRepository.kt:167` - **Fix:** "could not enroll a connect
  device after $ALLOCATION_ATTEMPTS attempts"
