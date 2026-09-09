# Provider description

A plan. A **provider** gets a **description**: one line of free text that says
what the provider is, in the words a tenant understands. The description is
optional. It can be given when the provider is registered, and a provider
without one is a normal provider.

The deploy dialog stops showing the raw provider type. It groups the server
types by provider name, and it shows the description of the provider next to
that name when the provider has one.

The words are the ones in the [glossary](GLOSSARY.md): *provider*, *provider
type*, *server type*, *deployment*, *admin CLI*.

## Why

The server type picker in the deploy dialog groups the server types by provider
type and prints that type as the heading of each card: `hetzner-cloud`,
`libvirt`, `aws`. That string is a key of the code. It says nothing to a tenant
about where the machine runs, and two providers of the same type collapse into
one card that no reader can tell apart.

The provider name is the better group. It is unique, so one card is one
provider, and it is not empty, so every card has a heading. The description
says what the name cannot: it is prose, written by the operator who registers
the provider, for the tenant who picks a machine.

The description is optional because the name already labels the card. A
provider with no description shows its name alone, which is what the console
shows today for a server. So no reader of the field needs the raw provider type
as a fallback.

## What the description is

One line, free text, at most 256 characters, any characters. It is not a name:
it is not unique, it has no pattern and it is never a key.

Absent and blank are one state. A request that omits the description, sends
`null`, or sends only whitespace stores `null`. Thus every reader has one case
to handle, not three. Examples for the seeded providers:

| Provider name | Type | Description |
|---|---|---|
| `hetzner-cloud-shared` | `hetzner-cloud` | Hetzner Cloud, Falkenstein |
| `aws-shared` | `aws` | AWS, eu-central-1 |
| `libvirt-local` | `libvirt` | Local libvirt host |

A provider has no update endpoint today, so a description that is not given at
registration cannot be added later. An edit endpoint is a follow-up, not part
of this change.

## Steps

### 1. The column

`blcks-model/src/main/resources/db/changelog/db.changelog-master.yaml`: add a
`description` column, `varchar(256)`, `nullable: true`, to the `providers`
table in the `initial-blcks-schema` changeset. The repository keeps one
changeset and it is edited in place, as the tenant delete columns were.

Then run `mise run dev:generate` for the jOOQ model, and
`mise run env:local:clean-start` for a database that has the column.

`contrib/data/blcks.sql` holds a `COPY public.providers (id, name, type,
created, updated)` with no rows. It keeps working, because the column list is
explicit. Refresh it with `mise run dev:data:dump` after the next seed so the
dump matches the table.

### 2. The model

`blcks-model/.../providers/ProviderEntity.kt`: add `val description: String?`
and read it in `toProviderEntity`. Document it as prose for the console, null
when the operator gave none.

`blcks-model/.../providers/ProvidersRepository.kt`: `create` gains a trailing
`description: String? = null` and writes `description?.takeIf { it.isNotBlank()
}`, which is where blank becomes null.

The parameter goes last, after `permissions`, rather than in the middle where
the repository's own style would put it. A defaulted trailing parameter leaves
every call site that does not care about the description compiling as it is,
and there are about fifteen of those in the tests. That is the point of an
optional field.

### 3. The validation and the service

`blcks-controller/.../controller/utils/NameValidators.kt`: add

```kotlin
val descriptionValidators: List<Validator> = listOf(LengthValidator(max = 256))

fun validateDescription(field: String, description: String?): List<ErrorMessage> =
    descriptionValidators.validate(field, description)
```

No `RequiredValidator`. `LengthValidator` returns no error for a null value, so
an absent description passes and a long one is refused with the per-field code
the console renders inline.

`blcks-controller/.../backend/provider/ProviderService.kt`: `create` gains the
same trailing `description: String? = null`, validates both fields in one
`throwIfInvalid` so a request with two bad fields gets both errors, and passes
the description on.

### 4. The API

Requests, each gains `val description: String? = null`. The default keeps a body
that omits the field valid:

- `controller/admin/model/AdminCreateProviderRequest.kt`
- `controller/providers/hetzner/model/CreateHetznerCloudProviderRequest.kt`
- `controller/providers/aws/model/CreateAwsProviderRequest.kt`
- `controller/providers/libvirt/model/CreateLibvirtProviderRequest.kt`

Responses, each gains `val description: String?`:

- `controller/admin/model/AdminProviderResponse.kt` and its `toResponse`
- `controller/providers/hetzner/model/HetznerCloudProviderResponse.kt`
- `controller/providers/aws/model/AwsProviderResponse.kt`
- `controller/providers/libvirt/model/LibvirtProviderResponse.kt`

Services and controllers pass the description through:
`HetznerCloudProviderService.create`, `AwsProviderService.create`,
`LibvirtProviderService.create`, the three provider controllers and
`AdminController.createProvider`.

`ServerTypeResponse` gains `providerDescription: String?`, read from
`provider.description`. It already carries `providerName`. Those two are what
the deploy dialog reads.

`ServerResponse` keeps `providerName` and `providerType` as they are. The
server list and the server view are not part of this change.

Run `mise run dev:generate` again for the OpenAPI document and the generated
clients. The generated TypeScript makes an optional field `description?:
string`, which the frontend reads as `string | undefined`.

### 5. The deploy dialog

`blcks-frontend/src/app/shared/server-type-picker/server-type-picker.ts`:

- `ServerTypeOption` gains `providerName: string` and `providerDescription?:
  string`.
- `ProviderGroup` becomes `{ providerName, providerType, providerDescription,
  serverTypes }`, and `groups` keys the map by `providerName` instead of
  `providerType`. Provider names are globally unique, so one card is one
  provider. Sort by `providerName`, which is the group key and is always there.
- `logoUrl` keeps taking the provider type: the logo files under
  `blcks-frontend/public/providers/` are named by type.

`server-type-picker.html`: the card header prints the provider name in place of
`{{ group.providerType }}`, keeping `font-mono` because a name is a key, and
adds the description after it in secondary text only when the group has one:

```html
<span class="font-mono fw-semibold">{{ group.providerName }}</span>
@if (group.providerDescription) {
  <span class="text-secondary">{{ group.providerDescription }}</span>
}
```

The `img` keeps `group.providerType` for its source and its alt text.

`deployment-wizard.ts` needs no change: it hands the generated
`ServerTypeResponse[]` straight to the picker, and the generated type will
carry the new fields.

### 6. The admin CLI

`blcks-admin-cli/.../provider/ProviderCreateCommand.kt`,
`ProviderCreateAwsCommand.kt`, `ProviderCreateHetznerCloudCommand.kt` and
`ProviderCreateLibvirtCommand.kt` each gain

```kotlin
private val description by option("--description", help = "What the console shows for this provider")
```

with no `.required()`, and pass it in the request. A Clikt option without
`required` is null when it is not given, which is the value the request wants.

`ProviderListCommand.kt` and `ProviderGetCommand.kt` print the description after
the type, and print nothing extra for a provider that has none.

### 7. The seeding

`mise.toml`, task `dev:seed`:

```
./gradlew -q :blcks-admin-cli:run --args="provider create-aws --name aws-shared --description 'AWS, eu-central-1'"
./gradlew -q :blcks-admin-cli:run --args="provider create-hetzner-cloud --name hetzner-cloud-shared --description 'Hetzner Cloud, Falkenstein'"
./gradlew -q :blcks-admin-cli:run --args="provider create-libvirt --name libvirt-local --description 'Local libvirt host'"
```

The seed gives every provider a description, because the local stack is what the
picker is looked at in. The `--args` string is one shell word for Gradle, so the
description is quoted inside it. Check the quoting by running the task: a broken
quote makes the option value the first word only.

The `server-type create` lines do not change. No deployed environment registers
a provider from a playbook: `env:dev:admin-cli` is run by hand, so there is
nothing else to adapt.

### 8. Tests and fixtures

The trailing defaulted parameter means the existing call sites of
`providersRepository.create`, `providerService.create` and `providerFixture` do
not change. What changes:

- `ModelTestbed.providerFixture` gains a trailing `description: String? = null`
  and passes it, so a test that wants a described provider can ask for one.
- `ProviderEntity(...)` is built by hand in `ServerResourcesFactoryTest`,
  `HetznerCloudProviderControllerTest`, `ServersControllerTest`, `LogTextTest`
  and `TestEntities.kt`. A data class constructor takes no defaulted parameter
  out of order, so give `description` a `= null` default on the entity too and
  these stay as they are.
- `ProvidersRepositoryTest`: a case that a provider created with no description
  reads back null, a case that a description is stored, and a case that a blank
  description reads back null.
- `HetznerCloudProviderControllerTest`: the description in the response.
- A controller test that a description over 256 characters is refused with the
  per-field error, next to the name case.

Frontend:

- The picker has no unit test. Its coverage is the story page
  `stories/server-type-picker-stories.ts`, which the Playwright story run
  drives. Its fixtures gain `providerName`, and a description on some of them
  but not all, so the story shows both cards. Give it a second provider of the
  type `hetzner-cloud`, which shows that two providers of one type are now two
  cards.
- `deployment-wizard.spec.ts`: the server type fixture gains `providerName`.

### 9. Documentation

`doc/GLOSSARY.md`, the **provider** entry: say that a provider has a name, which
is its key and which the console groups the server types by, and an optional
description, which is the line the console shows next to the name.

## Verification

- `mise run dev:generate` after the schema change and again after the API
  change.
- `mise run dev:controller:test:unit` for the model and controller tests.
- `mise run dev:frontend:test` for the wizard.
- `mise run env:local:clean-start` then `mise run dev:seed`, to prove the
  seeding commands and the quoting.
- Register one provider with no description through the admin CLI, then open
  the deploy dialog on a service that needs a server and read the card
  headings: the described providers show name and description, the last one
  shows its name alone.

## Not in this change

- An endpoint that edits the description of a provider.
- The description on `ServerResponse`, the server list and the server view.
- A description on any other entity.
