# Frontend patterns

How the Angular app in `blcks-frontend` talks to the API and shows the result. The
class-level rules are in [CODE.md](CODE.md#frontend-patterns); this document holds the
patterns that need more than one line.

## A request has three states

Every request a page makes has three outcomes, and the page shows each one.

| State   | The user sees                                            |
| ------- | -------------------------------------------------------- |
| loading | `common.loading` - the content is not there yet          |
| error   | an `alert-danger` with a message that names what failed  |
| value   | the content, or the empty text when the list has no rows |

A failed request is never silent: a list that shows no rows after a failed call looks
like an empty list.

## Use the helpers in `shared/load.ts`

Never `subscribe({ next })` in a component. Each helper owns the three states as signals
the template reads.

| Helper                              | Use it for                                                                  |
| ----------------------------------- | --------------------------------------------------------------------------- |
| `loaded(source, initial)`           | one request, declared in one line - `x.loading()`, `x.error()`, `x.value()` |
| `load(source, target)`              | one request into signals the component already has                          |
| `poll(factory, intervalMs, target)` | a value that changes while the page is open                                 |
| `loadOn(key, factory, target)`      | a request a click or a select runs again - only the newest answer is kept   |
| `pagedList(read, options)`          | a list endpoint that answers a page - see below                             |

A list page hands the three signals to `blcks-resource-list-page`, which renders them in
order: loading, error, empty, table. A page that is not a list wraps its content in
`blcks-request-state`, which renders the loading line and the error alert and projects
the content when there is neither.

```html
<blcks-request-state
  [loading]="x.loading()"
  [error]="x.error()"
  [errorText]="t().f.errorText"
>
  @if (x.value(); as v) { ... }
</blcks-request-state>
```

Angular creates projected content whether or not it is shown, so the host still guards
its own answer with `@if (x.value(); as v)` inside the wrapper. A template that reaches
into the answer without that guard throws while the request is still in flight.

```ts
protected readonly domains = loaded<DomainResponse[]>(
  inject(DomainsControllerService).listDomains(),
  [],
);
```

## A paginated list is one `pagedList`

A list endpoint that answers `PagedResponse<T>` is read through `pagedList` in
`shared/paged-list/paged-list.ts`. It owns which page is shown, the answer for it, and the loading
and error flags, so a view declares a paged list in one statement.

```ts
protected readonly deployments = pagedList(
  (page, pageSize) => this.deploymentsService.listDeployments(page, pageSize, true),
  { pageSize: 25 },
);
```

The template reads `x.items()`, `x.total()`, `x.page()`, `x.pageSize()`, `x.loading()` and
`x.error()`, and hands the paginator `x.goTo`:

```html
<blcks-paginator
  footer
  class="d-block mt-3"
  [page]="x.page()"
  [pageSize]="x.pageSize()"
  [total]="x.total()"
  (pageChange)="x.goTo($event)"
/>
```

`blcks-resource-list-page` and `blcks-resource-list-section` render the `[footer]` slot below the
table in the loaded, non-empty state alone, which is where the paginator goes.

Rules:

- **A filter change calls `reset()`**, not `goTo(0)`: the page a reader was on says nothing about a
  different list, and page four of a shorter one is empty.
- **A refresh button calls `refresh()`.** `pollMs` is for a list that grows while it is open, such
  as a log; without it a page is read once and then on demand.
- **`autoRead: false` is for a component whose request reads an `input()`**, because an input is
  bound after the constructor runs. Such a component calls `refresh()` from `ngOnInit`.
- **A count beside a title comes from `total()`**, not from the rows drawn, so an overview showing
  the first few of many still says how many there are.
- **A lookup that needs the whole list asks for `WHOLE_LIST_PAGE_SIZE`**, the largest page the
  backend serves. Use it for a picker over every option or an id-to-name map, never for a list a
  reader pages.

## A view shares its entity with its tabs

A view shell and its tabs show one entity. The shell reads it once into a store it
provides, and the tabs inject that store: they render in the shell's outlet, so they
inherit its injector.

```ts
@Injectable()
export class DomainStore {
  readonly id = inject(ActivatedRoute).snapshot.paramMap.get("id")!;
  readonly domain = loaded<DomainResponse | null>(
    inject(DomainsControllerService).getDomain(this.id),
    null,
  );
}
```

| Rule                                 | Detail                                                                                                                 |
| ------------------------------------ | ---------------------------------------------------------------------------------------------------------------------- |
| provide it on the component          | a route-level provider is built with the parent route's `ActivatedRoute` and cannot read the `:id`                     |
| the chrome always renders            | only the summary carries the three states, so a reader whose entity failed can still leave through the tabs            |
| what is read together fails together | the entity, its status and its versions are one `forkJoin`; two of the three draw a summary that is quietly incomplete |

A service of any type is shown by one shell, `ServiceViewShell`, with one store,
`ServiceStore`. What the type adds - where its service is read, how the configuration tab
sees it, whether older versions have a page, what a failed read says - is a `ServiceTypeView`
the type's `:id` route provides (`serviceViewRoute(PagesTypeView)`); the shell, the store and
every tab under the route inject it and know no type. A tab that needs the type's response
reads the store through `injectServiceStore<PageResponse>()`.

## A view's actions sit in one button bar

An entity view has one place for its actions: a `btn-group btn-group-sm` in the upper
right corner, projected into `blcks-page-header`. No action sits outside it, in the tab
bar, in the summary panel, or in a tab.

| Rule                                   | Detail                                                                                                                              |
| -------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| one group per view                     | `role="group"` with the feature's `view.actions` label; buttons carry no size class, the group carries `btn-group-sm`               |
| order                                  | navigation first (older version `←`), then edit, then deploy; edit is the one `btn-primary`, the rest are `btn-outline-secondary`   |
| an action that is a component          | its host is a nested `btn-group` (`host: { class: 'btn-group' }`), so bootstrap joins its borders; `blcks-service-deploy` does this |
| an action that is not always available | guard the button, not the group; the group stays where it is                                                                        |
| a view without actions                 | projects nothing (`server-view`, `environment-view`)                                                                                |
| a tab's own controls                   | are not entity actions and stay in the tab: the metrics window picker, the log refresh button                                       |

A version page (`java-spring-version`) follows the same rule: its group holds the
older/newer navigation and the link back to the current version. The list pages'
`[pageAction]` slot is the list counterpart, one "+ Add" button in the same corner.

## A tab's controls stand at the top of the tab

What scopes a tab - the environment it is about, the window it reads, a filter - stands
in one row at the top, `d-flex flex-wrap align-items-center gap-3 mb-3`, before
everything else the tab shows.

| Rule                       | Detail                                                                                                                            |
| -------------------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| at the top, left aligned   | above the description, the cards and the charts; never `justify-content-end`, so the controls line up with what stands under them |
| one row                    | the environment first, then the window; a control that does not fit the row is a tab that does two things                         |
| the tab owns it            | a sub tab that renders its own picker gives it up to the parent and reads it as an input                                          |
| an action is not a control | the tab's own action - `+ New export` - keeps the right of its row; entity actions belong to the view's button bar                |
| an action's own scope      | what an action acts on is asked for by the action itself; see the action menu below                                               |

## A scope is chosen in a dropdown

An environment is always picked with `blcks-environment-picker`, and a metrics window
always with `blcks-metrics-window-picker`, side by side in the tab's control row.

| Rule                          | Detail                                                                                                                             |
| ----------------------------- | ---------------------------------------------------------------------------------------------------------------------------------- |
| always a dropdown             | never a button group or cards: how many environments or windows there are is not ours to assume, and three today are ten later     |
| always the shared component   | it carries the label, the size and the element ids; a hand-written select repeats all three and drifts                             |
| rendered for one environment  | a reading that does not name its environment is one the reader has to guess the origin of                                          |
| one environment at a time     | a tab shows the data of the environment that is chosen and never of all of them at once, which would name no origin at all         |
| the state is shared too       | `ServiceEnvironmentChoice` holds it and `blcks-environment-scope` renders it, so a tab writes no picker logic of its own           |
| a history is the exception    | the activity log keeps the whole service as its default, because its own entries belong to no environment; it is the only one      |
| a row of a form picks its own | `environment-entity-list-select` gives each row a `form-select`, for the "pick one" placeholder the shared picker has no place for |
| the window may be null        | a tab reads its windows from the type's metrics config, so `selected` takes a null and the tab asks for nothing until one lands    |
| it scopes what is shown       | a picker is for a tab that reads one scope at a time; a scope that belongs to an _action_ goes in that action's menu               |

## An action asks for its environment in its own menu

An action that works on one environment - taking an export, deploying a version - names
the environments in a dropdown on its own button. A control standing beside a button
reads as filtering what is on screen, and leaves the reader to guess that the two belong
together. Choosing an entry carries the action out, or states the plan it would carry
out.

| Rule                        | Detail                                                                                                                    |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| the menu is the choice      | no selection to make first and no state to remember; the entry that is pressed is the environment that is acted on        |
| a header names the question | `dropdown-header` says what the list is - "From environment", "To environment"                                            |
| an entry that cannot run    | is shown and disabled, with the reason on the entry or in its `title`; hiding it sends the reader looking                 |
| what it costs is read late  | the environments are read when the menu opens, so a reader who never presses the button pays nothing                      |
| it closes on a click away   | `(document:click)` on the host with the menu's own element excluded, plus `(document:keydown.escape)`                     |
| a table below is unfiltered | the list a tab shows stays the whole history; the menu picks what the _next_ action does                                  |
| one environment at a time   | an action that would touch several confirms them one by one, so each outcome is its own; `blcks-service-deploy` does this |

The theme carries bootstrap's dropdown layer but no popper, so a menu is opened by the
component and placed by css; `.dropdown-menu-end` aligns one that sits at the right of
its row.

## A view's tabs are registered, not written into its template

Which tabs a deployment's view carries depends on the type it rolled out, and which tabs a
service's view carries depends on its type and on what it can do. They are registered in one list
each, `deployment-tabs.ts` and `service-tabs.ts`, and both the tab bar and the child routes are
built from it, so a tab cannot exist in the bar without a route or the other way round.

```ts
{
  path: 'endpoints',
  label: (messages) => messages.deployments.view.tab.endpoints,
  component: () => import('...').then((m) => m.DeploymentEndpointsTab),
  appliesTo: (deployment) =>
    deployment.service.type === POSTGRESQL_STANDALONE || deployment.service.type === JAVA_SPRING,
}
```

| Rule                             | Detail                                                                                                                                                                    |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| one list                         | the bar loops over it, the routes map over it; a condition in the shared template is the thing this replaces                                                              |
| `appliesTo` asks once            | a capability for a tab that depends on what the backend can do, the service type for a tab that renders that type's own                                                   |
| lazily loaded                    | a type's tab costs the deployments that do not carry it nothing                                                                                                           |
| the label comes from the catalog | a registration names a message, never a literal                                                                                                                           |
| an address that does not apply   | every tab has a route, matched before the deployment is read; the shell sends that reader to the first tab it carries                                                     |
| two gates, two moments           | a service tab gated on `types` is in the bar before the read lands, so a failed read can be left through it; one gated on `requires` (a capability) waits for the service |
| one component per tab            | a tab two types render differently (endpoints, metrics) is one registration whose component switches on the type, because a route is built per entry                      |
| a counterpart on the deployment  | every service tab that picks an environment has one in `deployment-tabs.ts`, rendering the same component with the environment named rather than picked                   |

## A tab that reads an environment says when there is none

A service that was rolled out nowhere has no machine, no bucket, no repository and no key, so a
tab that reads one of those has nothing to show. It says so in its own words, and never through an
empty list, a blank card or a command that cannot work.

`blcks-environment-scope` is that state, together with the picker; a tab hands it a
`ServiceEnvironmentChoice` and the sentence to say.

| Rule                          | Detail                                                                                                                     |
| ----------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| the sentence replaces the tab | the picker and the content go with it; half a tab beside an explanation reads as a tab that is loading                     |
| unless the tab still holds    | `keepsContent` puts the sentence above the content, for the archives an undeployed service still has                       |
| a failed read is not this     | `ServiceEnvironmentChoice.failed` keeps an unanswered read from reading as "deployed nowhere"; the tab shows its own error |
| it waits for the answer       | the sentence is gated on `loaded`, so it never flashes before the environments are in                                      |
| the tab's own words           | "no repository to read", "nothing to export yet"; what is missing is what the reader came for, not a shared sentence       |

## A secret is hidden until the reader asks for it

A password, a key or any other credential is rendered with `blcks-secret-value`, never as plain
text. It shows a mask of a fixed width, a **Show** toggle and the copy action, and it copies the
secret while it is still hidden - which is what a reader wants most of the time.

```html
<dd>
  <blcks-secret-value
    [value]="database.adminPassword"
    [label]="'the password'"
  />
</dd>
```

The mask does not follow the length of the secret, and the copy action's select fallback is only
given the value element while the secret is shown. A secret inside a command or a configuration
snippet stays in the snippet: it is copied as one block, and a masked word in the middle of a
command reads as part of the command.

## A status colour says activity, a health colour says wellbeing

A status is what the reconciliation jobs record: work outstanding (`pending`, amber), work
happening (`working`, yellow), work that failed (`error`, red) - or nothing to do. Health is
whether the thing answers. The two sit side by side everywhere, so they must not share a
colour for different reasons: a status with nothing to do is painted grey like `unknown`, and
green is health's alone. `TONE_COLORS` in `status-tone.ts` is the one place that decides this.

A deployment and a server call that quiet state `idle`, not `ok` - a word that promises a
judgment the colour withdraws.

## An entity is named the way a reader knows it

A service type addresses routes, endpoints and views, so it stays as it is wherever it
identifies something. Where it is only shown, it is rendered through the
`serviceTypeLabel` pipe - always, without exception - which says the same words the
navigation does: `java-spring` as "Java Spring", `postgresql-standalone` as "PostgreSQL".

```html
<td class="text-secondary">{{ service.type | serviceTypeLabel }}</td>
```

| Rule                         | Detail                                                                                                                                                                                          |
| ---------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| never a raw type on screen   | lists, cards, wizard steps, editor subtitles: all of them pipe it. The id belongs in the url, not in the page                                                                                   |
| one catalog                  | `common.serviceType`, keyed by the type; a type it has not learned yet renders as it arrived rather than as nothing                                                                             |
| server texts, console words  | the wizard, editor, steps, containers and options arrive in English and render through `localizeConfiguration` from `services.configuration`, keyed by type, id, attribute path and choice name |
| the heading says everything  | a service view is titled `serviceTitle(...)` - "PostgreSQL service orders version 3" - and carries no subtitle beside it                                                                        |
| the version is the service's | the configuration version, never something the type happens to number, and the title falls back to the name until it lands                                                                      |

## A dialog is the shared modal, a menu takes the keyboard

Every confirmation and every add-item form renders through `blcks-modal` in `shared/modal`,
and every menu the console opens itself carries `blcksMenuKeyboard` on the element that holds
its entries. Bootstrap's scripts are not loaded, so what those two do is what the reader gets.

| Rule                        | Detail                                                                                                                                        |
| --------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| one dialog                  | `blcks-modal` takes the title, projects the body and the `[footer]` buttons, and names itself with `aria-modal` and `aria-labelledby`         |
| the host decides on closing | the dialog emits `closed`; the host sets `[dismissible]` false while a request is on its way, and Escape and the close button then do nothing |
| the focus is kept           | the dialog takes the focus when it opens, keeps Tab inside itself, and hands the focus back when it closes                                    |
| a menu answers to the keys  | `blcksMenuKeyboard [open]` focuses the first entry when the menu opens; the arrow keys, Home and End walk the entries, disabled ones skipped  |
| a withdrawn entry says why  | the reason stands in the entry as text (`neverDeployed`, `pendingHint`), never in a `title` alone - a title reaches no touch screen           |
| a step says what is missing | a wizard step that does not pass marks its controls touched on Continue; the button is not disabled without a word                            |

## A page names its rows and its exits the same way

| Rule                              | Detail                                                                                                                                              |
| --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| a row's name is one link          | `<a class="font-mono fw-semibold text-decoration-none">` in a plain `<td>`, in every list and every overview section                                |
| a create page has one cancel      | `× Cancel` as a `btn-link px-0` in the page header, the way the wizards and the editor have it; nothing beside the submit button                    |
| creating lands on the created     | the domain, the environment, the service and the deployment each open the entity they made - the rule the editor's save follows too                 |
| a chooser is a step to go back to | the service wizard's cancel drops the chosen type and shows the type chooser again, `?type=` with it; only the chooser's own cancel leaves the page |

## Editing returns to what was edited

Leaving an editor puts the reader back on the entity they were editing, saved or
cancelled. A list or the home page makes them find it again and hides whether the change
landed.

| Rule                          | Detail                                                                                                                       |
| ----------------------------- | ---------------------------------------------------------------------------------------------------------------------------- |
| save returns to the entity    | the view of the service that was edited, `['/services', type, id]`, never `/home` and never the type's list                  |
| cancel goes to the same place | the back link, the cancel button and the footer cancel all use one route                                                     |
| one route, computed once      | the editor holds it as a signal the template binds, so the exits cannot drift apart                                          |
| the type comes from the data  | the loaded service names its own type; the host's `expectedType` and the route's `serviceType` stand in until the read lands |
| nowhere to return to          | only a route that cannot name the entity falls back to `/home`                                                               |

## Rules

- **Set the error signal in every error branch.** A `loaded` flag alone cannot tell a
  failed call from an empty one.
- **A failed poll tick sets `error`; polling continues.** `poll()` does this; a
  hand-written `timer` chain needs a `catchError` inside the `switchMap`.
- **The error text names what failed.** Each feature has its own `errorText` key;
  `common.list.errorText` is the list shell's fallback only.
- **A repeated request must not land out of order.** `load()` does not cancel, `loadOn`
  does. Where two reads write the same place - a log's page and its live tail - put both
  through one `switchMap`.
- **Do not request the same entity twice.** A tab reads its view's store.
- **A control that fetches renders the same three states.** The `dynamic-form` controls -
  `artifact-upload`, `entity-list-select`, `environment-entity-list-select` and
  `service-link-select` - own theirs inline: they sit inside a field, whose spacing they set
  with their own `mb-*`, and the wrapper has no say over that.
- **An error that leaves the content up stays inline.** The logs tab shows a failed live
  tick over the lines it already has, so its alert is not the wrapper's, which replaces the
  content it guards.
- **Chrome is exempt.** The sign-in state behind the sidebar renders a failed `whoami` as
  signed out, on purpose. A mutation reports through `blcks-form-errors`.

## Related

- [CODE.md](CODE.md#frontend-patterns) - why the frontend sends ids, never names
- [GLOSSARY.md](../GLOSSARY.md) - the words for the entities a page shows
