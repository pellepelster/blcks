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
      [requiresServer]="..."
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

## A tab's controls stand at the top of the tab

What scopes a tab - the environment it is about, the window it reads, a filter - stands in
one row at the top of the tab, left aligned, before everything the tab shows.

```html
<div class="page">
  <div class="d-flex flex-wrap align-items-center gap-3 mb-3">
    <blcks-environment-picker ... />
    <blcks-metrics-window-picker ... />
  </div>

  <!-- what the tab shows -->
</div>
```

| Rule                       | Detail                                                                                                                                                 |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| at the top                 | the control row is the first thing in the tab, above the description, the cards and the charts                                                         |
| left aligned               | `d-flex flex-wrap align-items-center gap-3 mb-3`, never `justify-content-end`: the controls line up with what stands under them                        |
| one row                    | the environment first, then the window; a control that does not fit the row is a tab that does two things                                              |
| the tab owns it            | a control that scopes a panel of the tab belongs to the tab: a sub tab that renders its own picker gives it up to the parent, and reads it as an input |
| an action is not a control | the tab's own action - `+ New export` - keeps the right of its row; the actions of the entity are the view's, see the button bar above                 |
| an action's own scope      | what an action acts on is asked for by the action, not by a control beside it: see "An action asks for its environment in its own menu"                |

## An environment is chosen in a dropdown

A control that picks an environment is always a dropdown, and the dropdown is always
`blcks-environment-picker`. A tab that shows one environment at a time - a log, a
metric, a connection - puts the picker in the control row of the tab, never in the
view's button bar.

```html
<blcks-environment-picker
  [choices]="choices()"
  [selected]="selected()"
  (selectedChange)="onEnvironmentChange($event)"
/>
```

| Rule                          | Detail                                                                                                                                                                   |
| ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| always a dropdown             | never a button group, and never a list of cards: how many environments a tenant has is the tenant's business, and a control that holds two of them today holds ten later |
| always the shared component   | `blcks-environment-picker` carries the label, the size and the element ids; a hand-written select repeats all three and drifts from them                                 |
| rendered for one environment  | a reading that does not name its environment is one the reader has to guess the origin of                                                                                |
| every environment together    | a view that also reads all of them offers that as the first entry of the same dropdown, with an empty id; it is not a control of its own                                 |
| a row of a form picks its own | `environment-entity-list-select` gives each row a `form-select`, because a row carries a "pick one" placeholder that the shared picker has no place for                  |
| it scopes what is shown       | the picker is for a tab that reads one environment at a time. An environment that scopes an _action_ belongs to that action's menu, below                                |

## Editing returns to what was edited

Leaving an editor puts the reader back on the entity they were editing, whether they saved or
cancelled. What they were working on is what they should be looking at afterwards; a list or the
home page makes them find it again, and hides whether the change landed.

```ts
// service-editor.ts
protected readonly serviceRoute = computed(() => {
  const type = this.serviceType() || this.expectedType() || this.route.snapshot.data['serviceType'];
  return type ? ['/services', type, this.id] : ['/home'];
});
```

| Rule                          | Detail                                                                                                                        |
| ----------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| save returns to the entity    | the view of the service that was edited, `['/services', type, id]`, never `/home` and never the type's list                   |
| cancel goes to the same place | leaving without saving is still leaving that editor; the back link, the cancel button and the footer cancel all use one route |
| one route, computed once      | the editor holds it as a signal the template binds, so the three exits cannot drift apart                                     |
| the type comes from the data  | the loaded service names its own type; the host's `expectedType` and the route's `serviceType` stand in until the read lands  |
| nowhere to return to          | only a route that cannot name the entity falls back to `/home`                                                                |

## An action asks for its environment in its own menu

An action that works on one environment - taking an export, deploying a version - names
the environments in a dropdown on its own button. It does not take them from a picker
standing beside it: a control next to a button reads as filtering what is on screen, and
the reader is left to guess that the two belong together. Choosing an entry is what
carries the action out, or what states the plan it would carry out.

```html
<div class="dropdown" #menu>
  <button
    type="button"
    class="btn btn-primary dropdown-toggle"
    [attr.aria-expanded]="menuOpen()"
    (click)="toggleMenu()"
  >
    + {{ t().services.exports.action }}
  </button>
  <ul class="dropdown-menu" [class.show]="menuOpen()">
    <li>
      <h6 class="dropdown-header">
        {{ t().services.exports.fromEnvironment }}
      </h6>
    </li>
    @for (environment of environments(); track environment.environmentId) {
    <li>
      <button
        type="button"
        class="dropdown-item"
        (click)="createFor(environment)"
      >
        {{ environment.environmentName }}
      </button>
    </li>
    }
  </ul>
</div>
```

| Rule                        | Detail                                                                                                                                                                              |
| --------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| the menu is the choice      | there is no selection to make first and no state to remember; the entry that is pressed is the environment that is acted on                                                         |
| a header names the question | `dropdown-header` says what the list is - "From environment", "To environment" - so the names below it are not four bare words                                                      |
| an entry that cannot run    | is shown and disabled, with the reason on the entry or in its `title` (an export already running there, an environment already on this version); hiding it sends the reader looking |
| what it costs is read late  | the environments are read when the menu opens, not with the page: a reader who never presses the button pays nothing                                                                |
| it closes on a click away   | `(document:click)` on the host, with the menu's own `viewChild` element excluded, plus `(document:keydown.escape)`                                                                  |
| a table below is unfiltered | the list a tab shows stays the whole history; the menu picks what the _next_ action does, not what is on screen                                                                     |
| one environment at a time   | an action that would touch several confirms them one by one, so each outcome is its own; `blcks-service-deploy` does this                                                           |

## The metrics window is chosen in a dropdown

The window a metrics tab reads - 15 minutes, 24 hours, 30 days - is picked the same way
an environment is, and for the same reason: which windows a type offers comes from its
metrics config, so a control that holds three of them today holds seven later. The
dropdown is `blcks-metrics-window-picker`, and it stands in the same control row as the
environment, to the right of it.

```html
<blcks-metrics-window-picker
  [choices]="ranges()"
  [selected]="range()"
  (selectedChange)="onRangeChange($event)"
/>
```

Its `selected` takes a null, because a tab that reads the windows from the metrics config
has none until that answer lands. The picker then shows the first window, and the tab asks
for nothing until it has one.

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
