# Frontend patterns

How the Angular app in `blcks-frontend` talks to the API and shows the result. The
class-level rules are in [CODE.md](CODE.md#frontend-patterns); this document
holds the patterns that need more than one line.

## A request has three states

Every request a page makes has three outcomes, and the page shows each one:

| State   | The user sees                                            |
| ------- | -------------------------------------------------------- |
| loading | `common.loading` - the content is not there yet          |
| error   | an `alert-danger` with a message that names what failed  |
| value   | the content, or the empty text when the list has no rows |

A failed request is never silent. A list that shows no rows after a failed call looks
like an empty list.

## Use the helpers in `shared/load.ts`

Do not write `subscribe({ next })` in a component. Use one of the three helpers. Each
one owns the three states as signals that the template reads:

| Helper                              | Use it for                                                                  |
| ----------------------------------- | --------------------------------------------------------------------------- |
| `loaded(source, initial)`           | one request, declared in one line - `x.loading()`, `x.error()`, `x.value()` |
| `load(source, target)`              | one request into signals the component already has                          |
| `poll(factory, intervalMs, target)` | a value that changes while the page is open                                 |
| `loadOn(key, factory, target)`      | a request a click or a select runs again - only the newest answer is kept   |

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
></blcks-resource-list-page>
```

A page that is not a list renders the same three branches itself, in the same order.

## A view shares its entity with its tabs

A view shell and its tabs show one entity. The shell reads it once into a store it
provides, and the tabs inject that store: the tabs are rendered in the shell's outlet,
so they inherit its injector.

```ts
@Injectable()
export class DomainStore {
  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;
  readonly domain = loaded<DomainResponse | null>(
    inject(DomainsControllerService).getDomain(this.id),
    null,
  );
}

@Component({ ..., providers: [DomainStore] })
export class DomainView {
  protected readonly domain = inject(DomainStore).domain;
}
```

Provide the store on the **component**, not on the route: a route-level provider is
built with the parent route's `ActivatedRoute` and cannot read the `:id`.

The shell's chrome - the header and the tab bar - renders whatever the load does. Only
the summary carries the three states, so a reader whose entity failed to load can still
leave through the tabs, and `routerLinkActive` still marks the tab it arrived on.

What a shell reads together, it fails together: the entity, its status and its versions
are one `forkJoin`, because a page drawn with two of the three shows a summary that is
quietly incomplete.

## A view's actions sit in one button bar

An entity view has one place for its actions: a `btn-group btn-group-sm` in the upper
right corner, projected into `blcks-page-header`. Every action a reader can invoke on the
entity - edit, older version, deploy - is a button of that group. No action sits outside
the group, in the tab bar, in the summary panel, or in a tab.

```html
<blcks-page-header
  [title]="service()?.name ?? ''"
  [subtitle]="t().pages.view.subtitle"
>
  <div
    class="btn-group btn-group-sm"
    role="group"
    [attr.aria-label]="t().pages.view.actions"
  >
    <a routerLink="edit" class="btn btn-primary">✎ {{ t().pages.view.edit }}</a>
    <blcks-service-deploy
      [serviceId]="..."
      [serviceName]="..."
      [version]="..."
    />
  </div>
</blcks-page-header>
```

| Rule                                   | Detail                                                                                                                                                 |
| -------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| one group per view                     | `role="group"` with the feature's `view.actions` label; the buttons are `btn` without a size class, the group carries `btn-group-sm`                   |
| order                                  | navigation first (older version `←`), then edit, then deploy; the edit action is the one `btn-primary`, the others are `btn-outline-secondary`         |
| an action that is a component          | its host is a nested `btn-group` (`host: { class: 'btn-group' }`), so bootstrap joins its border with the neighbours; `blcks-service-deploy` does this |
| an action that is not always available | guard the button, not the group; the group stays where it is                                                                                           |
| a view without actions                 | projects nothing; the header renders the title and subtitle alone (`deployment-view`, `domain-view`)                                                   |
| a tab's own controls                   | are not entity actions and stay in the tab: the metrics range picker, the log refresh button                                                           |

A version page (`java-spring-version`) is a view of one stored version and follows the
same rule: its group holds the older/newer navigation and the link back to the current
version.

The list pages' `[pageAction]` slot is the list counterpart: one "+ Add" button in the same
corner of `blcks-resource-list-page`.

## Rules

- **Set the error signal in every error branch.** A `loaded` flag alone cannot tell
  a failed call from an empty one.
- **A failed poll tick sets `error`; polling continues.** `poll()` does this. A
  hand-written `timer` chain needs a `catchError` inside the `switchMap`.
- **The error text names what failed.** Each feature has its own `errorText` key;
  `common.list.errorText` is the list shell's fallback only.
- **A repeated request must not land out of order.** `load()` does not cancel; `loadOn`
  does. Drive the request from the signal the user changes. Where two reads write the same
  place - a log's page and its live tail - put both through one `switchMap`, so the newer
  read drops the older instead of landing on top of it.
- **Do not request the same entity twice.** A tab reads its view's store, as above.
- **A control that fetches renders the same three states.** `entity-list-select` and
  `service-link-select` own theirs inline: nothing is empty until its listing has landed.
- **Chrome is exempt.** The sign-in state behind the sidebar renders a failed `whoami`
  as signed out, on purpose. A mutation reports through `blcks-form-errors`, not here.

## Related

- [CODE.md](CODE.md#frontend-patterns) - why the frontend sends ids, never names
- [GLOSSARY.md](../GLOSSARY.md) - the words for the entities a page shows
