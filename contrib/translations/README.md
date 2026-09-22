# translations

Writes [translations.yaml](../../translations.yaml): every text a user reads, in English and in
German, beside the comments and the proposals a person wrote there.

```
mise run dev:translations
```

## What is generated and what is yours

| Field        | Written by | On a run                    |
| ------------ | ---------- | --------------------------- |
| `kind`, `at` | the run    | read from the sources again |
| `en`, `de`   | the run    | read from the sources again |
| `comment`    | a person   | carried over untouched      |
| `proposal`   | a person   | carried over untouched      |

A text is changed where it lives and the file is written again. A comment or a proposal is written
into `translations.yaml` itself and lives nowhere else, **so this is not a file to delete and write
again**.

Write a note in a `comment` field and not as a `#` line. A `#` line is lost when the file is
written again, because the writer holds the data and not the lines around it.

```yaml
console.common.column.provisionerStatus:
  kind: text
  en: Provisioner status
  de: Provisioner Status
  comment: >-
    The CLI says "provisioner status" too. The case differs by design, so leave it.
  proposal:
    finding: P15
    reason: A German compound takes a hyphen.
    de: Provisioner-Status
```

## What a run reports

Nothing here removes a comment or a proposal; both are reports, and a person decides.

- **orphaned** - its entry is gone, so it is moved to the `orphaned` block at the end of the file
  rather than dropped.
- **the source already says this** - the proposal is in the source now, so it can go and its
  finding can be closed.

## Where the texts come from

| Source     | English                                    | German                                                     |
| ---------- | ------------------------------------------ | ---------------------------------------------------------- |
| console    | `messages.en.ts`                           | `messages.de.ts`                                           |
| controller | the service managers, read from the Kotlin | the `services.configuration` overrides of `messages.de.ts` |
| cli        | `blcks-cli/internal/cli`                   | none                                                       |

The console catalogs are bundled with esbuild and imported, so nothing parses them by hand.

The controller texts are read from the Kotlin, so that the generator needs no running stack. The
keys are the ids `ServiceFrontendConfiguration` addresses its nodes by, which is what the German
overrides are keyed by too, so the two languages pair up. 51 of the 54 overrides find their English
text this way; the three that do not are `steps.general.title`, which the console adds itself and
the controller never sends.

A text a service manager builds while it answers a request, such as the title of a connect port,
carries an interpolation and is left out.

## What the file says

`de: null` is a text that reaches a German reader in English. There are 175 of them: the 171 of the
CLI, which has no catalog at all, and four controller texts with no override. That gap is P2 of
[pre-release-review.md](../../doc/reviews/pre-release-review.md).

A `proposal` names the finding it comes from, so the review and the file stay tied together. The 24
that are there now come from [glossary-conformance.md](../../doc/reviews/glossary-conformance.md)
(G4, G5) and [pre-release-review.md](../../doc/reviews/pre-release-review.md) (P12 to P19, P30).
