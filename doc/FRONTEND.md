# Frontend patterns

How the Angular app in `blcks-frontend` talks to the API and shows the result. The
class-level rules are in [CLAUDE.md](../CLAUDE.md#frontend-patterns); this document
holds the patterns that need more than one line.

## A request has three states

Every request a page makes has three outcomes, and the page shows each one:

| State     | The user sees                                              |
| --------- | ---------------------------------------------------------- |
| loading   | `common.loading` - the content is not there yet             |
| error     | an `alert-danger` with a message that names what failed     |
| value     | the content, or the empty text when the list has no rows    |

A failed request is never silent. A list that shows no rows after a failed call looks
like an empty list. 

## Use the helpers in `shared/load.ts`

Do not write `subscribe({ next })` in a component. Use one of the three helpers. Each
one owns the three states as signals that the template reads:

| Helper                          | Use it for                                                         |
| ------------------------------- | ------------------------------------------------------------------ |
| `loaded(source, initial)`       | one request, declared in one line - `x.loading()`, `x.error()`, `x.value()` |
| `load(source, target)`          | one request into signals the component already has                  |
| `poll(factory, intervalMs, target)` | a value that changes while the page is open                     |

A list page hands the three signals to `app-resource-list-page`, which renders the
states in this order: loading, error, empty, table.

```ts
protected readonly domains = loaded<DomainResponse[]>(
  inject(DomainsControllerService).listDomains(),
  [],
);
```

```html
<blcks-resource-list-page
  [loading]="domains.loading()"
  [error]="domains.error()"
  [empty]="domains.value().length === 0"
  [errorText]="t().domains.list.errorText"
  [emptyText]="t().domains.list.emptyText"
>
```

A page that is not a list renders the same three branches itself, in the same order.

## Rules

- **Set the error signal in every error branch.** A `loaded` flag alone cannot tell
  a failed call from an empty one.
- **A failed poll tick sets `error`; polling continues.** `poll()` does this. A
  hand-written `timer` chain needs a `catchError` inside the `switchMap`.
- **The error text names what failed.** Each feature has its own `errorText` key;
  `common.list.errorText` is the list shell's fallback only.
- **A repeated request must not land out of order.** `load()` does not cancel. Drop
  an answer for a value the user left, or drive the request from a signal through
  `switchMap`.
- **Do not request the same entity twice.** A tab reads what its parent view holds.

## Related

- [ARCHITECTURE.md](../ARCHITECTURE.md#frontend) - why the frontend sends ids, never names
- [GLOSSARY.md](GLOSSARY.md) - the words for the entities a page shows
