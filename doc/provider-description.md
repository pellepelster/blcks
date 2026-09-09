# Provider description

A plan. A **provider** gets a **description**: one line of free text that says
what the provider is, in the words a tenant understands. The description is
given when the provider is registered, and it cannot be left out. The deploy
dialog shows it in the place where it now shows the raw provider type.

The words are the ones in the [glossary](GLOSSARY.md): *provider*, *provider
type*, *server type*, *deployment*, *admin CLI*.

## Why

The server type picker in the deploy dialog groups the server types by provider
type and prints that type as the heading of each card: `hetzner-cloud`,
`libvirt`, `aws`. That string is a key of the code. It says nothing to a tenant
about where the machine runs, and two providers of the same type collapse into
one card that no reader can tell apart.

A description is written by the operator who registers the provider, for the
tenant who picks a machine. The provider name has the same problem as the type:
it is a key, it must match `[a-z][a-z0-9-]*`, and it is used in the admin CLI
and in log lines. So the description is a new field, not a new use of the name.

The description is mandatory because the console has no fallback to show. An
optional description would mean every reader of it carries the raw type as a
second case, which is the case this change removes.

## What the description is

One line, free text, 1 to 256 characters, any characters. It is not a name: it
is not unique, it has no pattern and it is never a key. Examples for the seeded
providers:

| Provider name | Type | Description |
|---|---|---|
| `hetzner-cloud-shared` | `hetzner-cloud` | Hetzner Cloud, Falkenstein |
| `aws-shared` | `aws` | AWS, eu-central-1 |
| `libvirt-local` | `libvirt` | Local libvirt host |

A provider has no update endpoint today, so *mandatory at creation* is the whole
lifecycle of the field. An edit endpoint is a follow-up, not part of this
change.

## Steps

### 1. The column

`blcks-model/src/main/resources/db/changelog/db.changelog-master.yaml`: add a
`description` column, `varchar(256)`, `nullable: false`, to the `providers`
table in the `initial-blcks-schema` changeset. The repository keeps one
changeset and it is edited in place, as the tenant delete columns were.

Then run `mise run dev:generate` for the jOOQ model, and
`mise run env:local:clean-start` for a database that has the column.

`contrib/data/blcks.sql` holds a `COPY public.providers (id, name, type,
created, updated)` with no rows. It keeps working, because the column list is
explicit. Refresh it with `mise run dev:data:dump` after the next seed so the
dump matches the table.

### 2. The model

`blcks-model/.../providers/ProviderEntity.kt`: add `val description: String` and
read it in `toProviderEntity`.

`blcks-model/.../providers/ProvidersRepository.kt`: `create` takes `description`
after `type` and writes it. Guard it next to `EntityName.requireValid(name)`
with `require(description.isNotBlank())`, the model's last-resort invariant.

### 3. The validation and the service

`blcks-controller/.../controller/utils/NameValidators.kt`: add

```kotlin
val descriptionValidators: List<Validator> =
    listOf(RequiredValidator(), LengthValidator(min = 1, max = 256))

fun validateDescription(field: String, description: String): List<ErrorMessage> =
    descriptionValidators.validate(field, description)
```

`blcks-controller/.../backend/provider/ProviderService.kt`: `create` takes
`description`, validates it together with the name
(`(validateEntityName("name", name) + validateDescription("description",
description)).throwIfInvalid()`) and passes it on. One `throwIfInvalid` for both
fields, so a request with two bad fields gets both errors.

### 4. The API

Requests, each gains a `description: String`:

- `controller/admin/model/AdminCreateProviderRequest.kt`
- `controller/providers/hetzner/model/CreateHetznerCloudProviderRequest.kt`
- `controller/providers/aws/model/CreateAwsProviderRequest.kt`
- `controller/providers/libvirt/model/CreateLibvirtProviderRequest.kt`

Responses, each gains a `description: String`:

- `controller/admin/model/AdminProviderResponse.kt` and its `toResponse`
- `controller/providers/hetzner/model/HetznerCloudProviderResponse.kt`
- `controller/providers/aws/model/AwsProviderResponse.kt`
- `controller/providers/libvirt/model/LibvirtProviderResponse.kt`

Services and controllers pass the description through:
`HetznerCloudProviderService.create`, `AwsProviderService.create`,
`LibvirtProviderService.create`, the three provider controllers and
`AdminController.createProvider`.

`ServerTypeResponse` gains `providerDescription`, read from
`provider.description`. That is what the deploy dialog reads.

`ServerResponse` keeps `providerName` and `providerType` as they are. The
server list and the server view are not part of this change.

Run `mise run dev:generate` again for the OpenAPI document and the generated
clients.

### 5. The deploy dialog

`blcks-frontend/src/app/shared/server-type-picker/server-type-picker.ts`:

- `ServerTypeOption` gains `providerName: string` and `providerDescription:
  string`.
- `ProviderGroup` becomes `{ providerName, providerType, providerDescription,
  serverTypes }`, and `groups` keys the map by `providerName` instead of
  `providerType`. Provider names are globally unique, so one card is one
  provider. Sort by description, which is what the reader sees.
- `logoUrl` keeps taking the provider type: the logo files under
  `blcks-frontend/public/providers/` are named by type.

`server-type-picker.html`: the card header prints
`{{ group.providerDescription }}` in place of `{{ group.providerType }}`, and
drops the `font-mono` class, because the text is prose and not a key. The
`img` keeps `group.providerType` for its source and its alt text.

`deployment-wizard.ts` needs no change: it hands the generated
`ServerTypeResponse[]` straight to the picker, and the generated type will
carry the new field.

### 6. The admin CLI

`blcks-admin-cli/.../provider/ProviderCreateCommand.kt`,
`ProviderCreateAwsCommand.kt`, `ProviderCreateHetznerCloudCommand.kt` and
`ProviderCreateLibvirtCommand.kt` each gain

```kotlin
private val description by option("--description", help = "What the console shows for this provider").required()
```

and pass it in the request.

`ProviderListCommand.kt` and `ProviderGetCommand.kt` print the description after
the type.

### 7. The seeding

`mise.toml`, task `dev:seed`:

```
./gradlew -q :blcks-admin-cli:run --args="provider create-aws --name aws-shared --description 'AWS, eu-central-1'"
./gradlew -q :blcks-admin-cli:run --args="provider create-hetzner-cloud --name hetzner-cloud-shared --description 'Hetzner Cloud, Falkenstein'"
./gradlew -q :blcks-admin-cli:run --args="provider create-libvirt --name libvirt-local --description 'Local libvirt host'"
```

The `--args` string is one shell word for Gradle, so the description is quoted
inside it. Check the quoting by running the task, because a broken quote makes
the option value the first word only.

The `server-type create` lines do not change. No deployed environment registers
a provider from a playbook: `env:dev:admin-cli` is run by hand, so there is
nothing else to adapt.

### 8. Tests and fixtures

Model:

- `ModelTestbed.providerFixture` gains `description: String = "test provider"`
  and passes it. Every caller that only wants a provider keeps working.
- `ProvidersRepositoryTest`: the new column in the create assertions, and a
  case that a blank description is refused.

Controller, the call sites of `providersRepository.create`,
`providerService.create` and `ProviderEntity(...)` that name their arguments
positionally:

- `EnvironmentServiceResourceGroupTest`, `SecretServiceTest`,
  `SecretLookupProviderTest`, `SecretsRepositoryTest`,
  `ServerTypesRepositoryTest`, `ActivityLogsRepositoryTest`,
  `ServerTypeServiceTest`, `AnsibleEventsServiceTest`,
  `ProviderCredentialsServiceTest`, `ServerResourcesFactoryTest`,
  `HetznerCloudProviderControllerTest`, `ServersControllerTest`,
  `LogTextTest`, `TestEntities.kt`, `ServiceFixtures.kt`.
- `HetznerCloudProviderControllerTest` also asserts the description in the
  response.
- A test that the create endpoint refuses a blank description with the
  per-field error, next to the name case.

Frontend:

- The picker has no unit test. Its coverage is the story page
  `stories/server-type-picker-stories.ts`, which the Playwright story run
  drives. Its fixtures gain `providerName` and `providerDescription`, and it
  gets a second provider of the type `hetzner-cloud`, which shows that two
  providers of one type are now two cards.
- `deployment-wizard.spec.ts`: the server type fixture gains the two fields.

### 9. Documentation

`doc/GLOSSARY.md`, the **provider** entry: say that a provider has a name, which
is its key, and a description, which is the line the console shows a tenant. Say
that the description is given when the provider is registered.

## Verification

- `mise run dev:generate` after the schema change and again after the API
  change.
- `mise run dev:controller:test:unit` for the model and controller tests.
- `mise run dev:frontend:test` for the picker and the wizard.
- `mise run env:local:clean-start` then `mise run dev:seed`, to prove the
  seeding commands and the quoting.
- Open the deploy dialog on a service that needs a server and read the card
  headings.

## Not in this change

- An endpoint that edits the description of a provider.
- The description on `ServerResponse`, the server list and the server view.
- A description on any other entity.
