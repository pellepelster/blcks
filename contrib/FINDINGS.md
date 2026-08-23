# Dead code audit - open findings

Whole-repository review for unused code and simplifications. Every item was verified by
repo-wide search (excluding generated jOOQ/OpenAPI code) when written, but this is a
snapshot: the safe, uncontroversial deletions went in with PR #16, and what is left needs
a judgement call about whether the code is a leftover or a caller not yet written. Re-check
an item before acting on it - the codebase has moved since.

Two things to know when reading this:

- "Test-only" means no production caller, but a real test does exercise it. Removing
  one deletes its test case too, so it is API pruning rather than dead-code removal.
- Framework-invoked code (Spring `@Component`/`@Bean`/`@Scheduled`, jOOQ and OpenAPI
  generated sources, Keycloakify pages) was excluded from the search, not missed.

## Test-only production API

The largest group by line count. All were checked by enumerating every file that
imports the type and reading the call sites in blcks-controller, blcks-core,
blcks-keycloak and the providers.

### EnvironmentService secret accessors

`blcks-controller/.../environment/EnvironmentService.kt:106-147` - eight public,
permission-checked accessors (`sshPrivateKey`, `sshPublicKey`, `clientCaPrivateKey`,
`clientCaCertificate`, `serverCaPrivateKey`, `serverCaCertificate`,
`backupEncryptionKey`, `rotateBackupEncryptionKey`), roughly 60 lines, called only by
`EnvironmentServiceTest`. The secrets are still *created* by `EnvironmentService.create`,
which is live; production reads them through `SecretService`/`SecretLookup` in the
provisioners instead. The private `secret(...)` helper exists only to serve these.

### Model repositories

Around 30 `get`/`list` overloads across eleven repositories. Production callers are
listed so it is clear what would remain:

- `DeploymentsRepository` (production uses `create`, `get(id)`, `list(permissions)`,
  `activeDeployments(service)`, `activeDeployments(permissions)`, `previousDeployment`,
  and - since the deployment create path took a server type - `activeDeployment` and
  `hasActiveDeployment`): `runningDeployments` (a 44-line join, and the only user of
  `DeploymentStatus.IN_PROGRESS`), `isActive`, the environment- and tenant-scoped
  `activeDeployments` overloads, `get(DeploymentResourceId)`, and the service,
  environment and tenant `list` overloads.
- `ServersRepository`: both non-environment `create` overloads - so the whole
  `TenantServerEntity` creation path is test-only, `ServerService` only ever creates
  environment servers - plus `get(ServerResourceId)`, `list(serverType)`, `list(tenant)`.
- `UserRepository` (production uses `create`, `getBySub`): `getUser(tenant, name)`,
  whose KDoc claims use "before permissions are established (registration, seeding,
  auth)" and is stale, plus `list`, `get(id)`, `get(name)`.
- `ServicesRepository`: `list(ResourceGroupId)`, and the entire `showDeleted` parameter
  axis of `get`/`list` - the only `showDeleted = true` caller in the repository is one
  line of `ServicesRepositoryTest`.
- `EnvironmentServersRepository`, `EnvironmentsRepository`, `ResourceGroupsRepository`,
  `ProvidersRepository`, `DomainsRepository`: assorted `get(name)`/`get(resourceId)`/
  `list(scope)` overloads each.
- `ActivityLogsRepository.get` (`ActivityLogService` only calls `log` and `list`) and
  `ServiceArtifactsRepository.artifacts(service, version)` (production reads the link
  table through `ArtifactsRepository.isReferenced`/`referencedArtifacts`).
- `EntityHealthRepository`: `list(EntityId, limit)` and `latest(EntityId)`; production
  `EntityHealthService.latest(UUID)` uses the UUID overloads.

Many of the dead `get(name)` overrides are forced by `NamedRepository`/
`BaseNamedRepository`, which nothing consumes polymorphically - the generic jobs use
`Repository<T, ID>`. Dropping that pair removes the obligation that created them.

### blcks-caddy

Production (`CaddyProxyManager`) uses `caddyConfig {}`, `updateApps`, `updateLogging`
and constructs `CaddyActiveHealthCheck`. The rest is test-only or never set:

- `CaddyManager.load()` and `config()` - its own doc already says "prefer updateApps".
- `CaddySubroute` and `CaddyAdmin`, never constructed; they exist so the round-trip
  parsing behind `load()`/`config()` has something to deserialize into.
- Never-set model fields: `CaddyRewrite.stripPathPrefix`, all four `CaddyServerLogs`
  fields (`enableAccessLog()` only builds the empty `CaddyServerLogs()`), `CaddyLog.level`,
  `CaddyLogFilterAction.value`.
- `CaddyRouteBuilder.handler(CaddyHandler)`, the escape hatch, has no caller at all -
  not even a test.

### Elsewhere

- `Provisioner.apply(Map<ResourceGroup, List<ResourceDiff>>)`
  (`blcks-controller/.../provisioner/Provisioner.kt:85-108`) - production uses `diff(...)`
  plus the suspend `apply(resources)`; only `ProvisionerTest` calls the map overload.
- `SecretService.generations()` (blcks-core) - one caller, `SecretServiceTest`. Removing
  it also orphans `SecretsRepository.listGenerations`.
- `KeycloakManager.findUserId`/`findGroupId` - used only inside `KeycloakManager` and its
  own integration test. Make both private.
- `LibvirtWrapper.reboot()`/`list()` and `LibVirtVm` - genuinely shared *test*
  infrastructure across modules (blcks-ansible integration tests, `LibvirtCleanupExtension`),
  so move toward testFixtures rather than delete.
- `AnsibleRolesRuntime.appliedRoles` and `LibvirtVmRuntime.running` - fields only
  integration tests read.
- `ResourcePermissions.Companion.parse(List<String>)` - production builds permissions
  through `adminPermissions()`/`tenantPermissions()` exclusively.
- `ModelTestbed.domainsRepository` and `EnvironmentFixture` in the blcks-model
  testFixtures - never referenced, unlike the rest of the fixtures.

## REST endpoints with no caller

Checked against hand-written frontend code, blcks-admin-cli, blcks-e2e and the infra
configs. Presence in the generated clients was ignored as evidence, since every endpoint
lands there by construction. Removing one also deletes its response DTO and shrinks both
generated clients.

| Endpoint | Location | Note |
| --- | --- | --- |
| `GET /api/v1/tenant/status` | `tenant/TenantsController.kt:23` | the whole controller exists for this one endpoint |
| `DELETE /api/v1/services/{id}` | `service/ServicesController.kt:100` | no delete UI anywhere; `ServiceService.delete` itself is live and tested |
| `GET /api/v1/deployments/{id}` | `deployment/DeploymentsController.kt:38` | the frontend has a list and a wizard, no detail page |
| `GET /api/v1/takeouts/{id}/status` | `takeout/TakeoutsController.kt:68` | `page-exports.ts` polls `listTakeouts` instead |
| `GET /api/v1/artifacts/{id}` | `artifact/ArtifactsController.kt:140` | provisioning never fetches artifacts over HTTP |
| `DELETE /api/v1/artifacts/{id}` | `artifact/ArtifactsController.kt:178` | `artifact-upload.ts` only uploads and lists |
| `GET /api/v1/activity-log/{entityId}` | `log/ActivityLogController.kt:47` | the frontend uses only the tenant-wide listing |
| `GET /api/v1/info` | `info/InfoController.kt:14` | the *route* has a job - it is the permitAll probe in `SecurityConfig` and the proxy-reachability probe in `CaddyProxyManagerIntegrationTest` - but the `"hello world"` body is scaffold |

Response fields no client reads: `statusTimestamp`/`healthTimestamp` on both
`ServiceStatusResponse` and `TenantStatusResponse`, `ArtifactResponse.contentType`/
`sha256`/`referenced`, `TakeoutResponse.sha256`, `ActivityLogResponse.actor`. Cheap to
keep, but they widen the wire contract for nothing.

## Staged features - keep or cut

Machinery with no production caller that looks deliberately built for what comes next.
Each needs a decision rather than a deletion.

- **The `/servers` frontend feature.** The `servers` route subtree (`ServerList`,
  `ServerAdd`) is unreachable: the side bar does not link it, and the only navigation to
  `/servers` is internal to the feature. It also builds `providers/<type>.png` image paths
  against a `public/providers/` directory holding only a `.gitkeep`. The single orphaned
  route in the app.
- **The postgres TLS chain.** `CaUtils.generateCertificate` (leaf certificates) has no
  production caller - production only generates root CAs, in `EnvironmentService`. Its one
  consumer type, `PostgresStandaloneRole` (with `PgbackrestS3Config`), and
  `DockerQuadletRole`/`DockerQuadletContainer` are likewise referenced only by integration
  tests. The underlying ansible roles *are* used by the site playbook; only the typed
  Kotlin wrappers are waiting for a caller.
- **The config-option and validator vocabulary**, roughly 1000 lines across backend and
  the matching frontend controls. Production service managers declare only `Text`,
  `EntityList` and `Artifact` options. `Number`, `Boolean`, `Choice` (with its factories)
  and `TypedKeyValue` exist only in unit tests; `List`, `KeyValue` and `Custom` options and
  all four `Validator` subclasses have no backend reference outside their own declaration,
  yet each has a frontend control and a `@JsonSubTypes` registration. Deliberately built
  as a two-sided framework, so this is speculative surface rather than dead code - but it
  is the largest single block of carried weight in the repository. Same story, smaller, for
  the frontend's `provideCustomControl` seam (no production registration) and
  `SecretType.ProviderApiKey`.

## Simplifications

- **`PageView` and `JavaSpringView`** are near-identical: the same two signals and the
  same two constructor subscribe blocks, differing only in the load endpoint and the edit
  action. The codebase already has the factoring for this in the generic
  `ServiceEditor`/`ServiceView` parameterized by `ServiceLoader`.
- **Six components hand-roll `subscribe({ next, error })`** for plain loads past the
  shared `load`/`loaded` helpers built to replace exactly that boilerplate:
  `page-view`, `java-spring-view`, `page-publish`, `page-endpoints`,
  `domain-configuration`, `domain-verify`. Not a mechanical swap - some deliberately want
  null-on-error rather than an error flag, so this wants a `loadOrNull` variant.
- **`ResourceProvisioner` declares a `LookupType` parameter that binds nothing**
  (`blcks-api/.../ResourceProvisioner.kt:8`): the supertype takes no lookup type, so
  both implementations spell out a third type argument for no reason.
- **The ssh-key tempfile helper is duplicated** between `AnsibleRolesProvisioner.apply`
  and `LibvirtWrapper.writePrivateKeyFile`. The ansible copy also lacks the trailing-newline
  fix the libvirt one has, which a shared helper in blcks-utils would give it for free.
  Related: `Ansible.applyRoles` disables host key checking twice, once through
  `ansible_ssh_common_args` in the generated inventory and once through
  `ANSIBLE_HOST_KEY_CHECKING` in the environment.
- **`TenantStatusResponse` and `ServiceStatusResponse` are structurally identical** and
  built by near-identical mapping code in their controllers. If the tenant status endpoint
  survives, one shared response type does.
- **`ServiceFrontendConfiguration.kt` copy-pastes `valueOf` and `validate`** for the
  create-wizard and the editor, differing only in a private `pathOf`.
- **Six write-only `updated` columns.** `tenants`, `environments`, `providers`,
  `resource_groups`, `server_types` and `deployments` carry an `updated` column no
  hand-written code reads or writes; only `domains`, `secrets`, `servers`, `services` and
  `takeouts` maintain theirs. Costs a Liquibase changeset plus jOOQ regeneration, so it is
  lower priority - but note the frontend renders "updated" as `-` for these, which is
  indistinguishable from "never updated".
- **Barrel over-export in the frontend.** `shared/index.ts`, `dynamic-form/index.ts` and
  `i18n/index.ts` export a good deal nothing imports from outside their own folder, and
  `wizard-form.ts` exports six helpers its own barrel comment calls internal. Also
  `blcks.config.ts` deep-imports `provideEntitySource` past the barrel it is meant to use.

## Fixes not applied

- **Every module's tests resolve real AWS credentials** from `pass` at configuration time,
  through the `environment(...)` block in `buildSrc/.../kotlin-conventions.gradle.kts`, and
  every module gets the mockito javaagent. AWS SDK usage exists only in the blcks-ansible,
  blcks-controller and blcks-s3 tests, and mockito only in blcks-controller. Scope both to
  the modules that need them, or to integration-tagged runs.
- **`zone.js` is probably removable** from blcks-frontend: the app is zoneless
  (`provideZonelessChangeDetection()`), there is no `polyfills` entry in `angular.json`,
  the storybook targets set `experimentalZoneless`, and nothing imports it. Verify
  `npm run test` and storybook still run after removing it, since some Angular test
  tooling auto-loads `zone.js/testing` when it is present.
- **Builds are not reproducible from a fresh checkout.** `kotlin-conventions` adds
  `mavenLocal()` and several `de.solidblocks:*:0.0.0` dependencies resolve from it, so a
  clean machine cannot build without those being published locally first. Left alone
  deliberately; noted because it surprises newcomers.

## Checked and clean

Recorded so the same ground is not covered twice: all testFixtures have real consumers;
every shared frontend component has a non-story consumer; no unbound `input()`/`output()`;
no dead component or global CSS; all nine Playwright specs target story routes that exist;
every mise task's gradle task, script and path resolves; `output/` (which holds ssh private
keys) is correctly gitignored; `contrib/data`, `contrib/pages/hugo` and
`contrib/seed-metrics.py` are all referenced; blcks-utils and blcks-storage are fully used;
and the provider abstraction earns its keep with two real implementations. The
`AnsibleEvent` variants that look unused are load-bearing - the polymorphic parser needs
every discriminator registered or parsing throws.
