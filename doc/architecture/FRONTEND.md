# Frontend patterns

The conventions the Angular app in `blcks-frontend` holds to across features. What one component
does is in that component; this document holds what must agree between all of them, and why. The
class-level rules are in [CODE.md](CODE.md#frontend-patterns).

## A request has three states

Every request a page makes ends as loading, as an error, or as a value, and the page shows each
one: the `common.loading` line, an `alert-danger` that names what failed, or the content - or the
empty text when a list has no rows.

A failed request is never silent. A list that draws no rows after a failed call looks to the
reader like an empty list.

## Use the helpers in `shared/load.ts`

Never `subscribe({ next })` in a component. `loaded`, `load`, `poll`, `loadOn`, `feed` and
`pagedList` each own the three states as signals a template reads. Which one to use is in their
documentation.

A list page hands the three signals to `blcks-resource-list-page`. A page that is not a list wraps
its content in `blcks-request-state`.

Angular creates projected content whether or not it is shown, so a host inside either wrapper
still guards its own answer with `@if (x.value(); as v)`. A template that reaches into the answer
without that guard throws while the request is still in flight.

## A paginated list is one `pagedList`

An endpoint that answers `PagedResponse<T>` is read through `pagedList`, which owns the page shown,
the answer for it, and the loading and error flags. `blcks-resource-list-page` and
`blcks-resource-list-section` render the `[footer]` slot below the table in the loaded, non-empty
state alone, which is where the paginator goes.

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

## A mutation reports what the backend answered

A read renders its failure through the shared wrappers. A mutation - a create, an update, a
delete, an upload - has no wrapper: it reports through `blcks-form-errors`.

| Rule                               | Detail                                                                                                                  |
| ---------------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| every mutation has an error branch | a refused save with none looks to the reader like nothing happened                                                      |
| the backend's words, not ours      | `toErrorMessages(error, fallback)` carries the response's own messages; a literal in its place throws the answer away   |
| the fallback names the action      | the feature's own `failed` message, for a response that carries no body                                                 |
| the error branch clears the flag   | `submitting` is set back, or the form stays locked after the failure it just reported                                   |
| the errors are cleared on submit   | so the second try does not still show the first one's message                                                           |
| a field error needs a field        | a host passes `[inlineFields]` for the fields it renders; an error naming any other field has nowhere to go and is lost |
| a form of choices                  | a wizard step with no inputs sets `[includeFieldErrors]`, because it renders no field to carry them                     |

## A view shares its entity with its tabs

A view shell and its tabs show one entity. The shell reads it once into a store it provides, and
the tabs inject that store: they render in the shell's outlet, so they inherit its injector.

| Rule                                 | Detail                                                                                                                 |
| ------------------------------------ | ---------------------------------------------------------------------------------------------------------------------- |
| provide it on the component          | a route-level provider is built with the parent route's `ActivatedRoute` and cannot read the `:id`                     |
| the chrome always renders            | only the summary carries the three states, so a reader whose entity failed can still leave through the tabs            |
| what is read together fails together | the entity, its status and its versions are one `forkJoin`; two of the three draw a summary that is quietly incomplete |

A service of any type is shown by one shell with one store. What the type adds - where its service
is read, how the configuration tab sees it, whether older versions have a page, what a failed read
says - is the `ServiceTypeView` its `:id` route provides. The shell, the store and every tab under
the route inject it and know no type.

## A view's actions sit in one button bar

An entity view has one place for its actions: a `btn-group btn-group-sm` in the upper right
corner, projected into `blcks-page-header`. No action sits outside it, in the tab bar, in the
summary panel, or in a tab.

| Rule                                   | Detail                                                                                                                            |
| -------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| one group per view                     | `role="group"` with the feature's `view.actions` label; buttons carry no size class, the group carries `btn-group-sm`             |
| order                                  | navigation first (older version `←`), then edit, then deploy                                                                     |
| an action that is a component          | its host is a nested `btn-group`, so bootstrap joins its borders                                                                  |
| an action that is not always available | guard the button, not the group; the group stays where it is                                                                      |
| a view without actions                 | projects nothing                                                                                                                  |
| a tab's own controls                   | are not entity actions and stay in the tab: the metrics window picker, the log refresh button                                     |

A version page follows the same rule. The list pages' `[pageAction]` slot is the list counterpart,
one `+ Create` button in the same corner, and `[sectionAction]` is the embedded list's. Several
embedded lists can share one screen, as on the home page, so a section's `+ Create` is outlined.

## A button's colour says what it is for

A bootstrap variant is not decoration. Each one means a thing, and one action keeps its meaning on
every screen it appears on.

| Class                   | What it is for                                                                  |
| ----------------------- | --------------------------------------------------------------------------------- |
| `btn-primary`           | the one action a screen is for: a view's edit, a form's submit, a list page's `+ Create` |
| `btn-outline-secondary` | every other action standing beside it: a tab's own action, an embedded list's `+ Create` |
| `btn-outline-primary`   | an add-row `+ Add`, and an option tile of a picker                                |
| `btn-outline-danger`    | an action that destroys something, and the remove button of a form row           |
| `btn-link`              | an exit: the `× Cancel` of a create page, a back link                            |

- **One `btn-primary` a screen.** Two of them name no first action at all.
- **A trigger is outlined, a dialog's footer is filled.** The button that opens a dialog stands
  among the view's other actions and is painted like them; inside `blcks-modal` the choice is the
  whole screen, so `btn-secondary` cancels and `btn-danger` or `btn-primary` carries it out.
- **The same action keeps one colour** wherever it is offered; a reader learns it once.
- **An action that opens a dialog ends in `...`,** three full stops, never the one character `…`.
  The CLI writes it that way too, thus the two read alike.
- **An add-row button stands under its rows, on the left, and reads `+ Add`.** That is where
  the new row appears; the label above the rows names what is added, and a reason for a disabled
  Add stands right under it.

## A tab's controls stand at the top of the tab

What scopes a tab - the environment it is about, the window it reads, a filter - stands in one row
at the top, before everything else the tab shows.

| Rule                       | Detail                                                                                                                            |
| -------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| at the top, left aligned   | above the description, the cards and the charts; never `justify-content-end`, so the controls line up with what stands under them |
| one row                    | the environment first, then the window; a control that does not fit the row is a tab that does two things                         |
| the tab owns it            | a sub tab that renders its own picker gives it up to the parent and reads it as an input                                          |
| an action is not a control | a tab's own action keeps the right of its row; entity actions belong to the view's button bar                                     |
| an action's own scope      | what an action acts on is asked for by the action itself                                                                          |

## A scope is chosen in a dropdown

An environment is always picked with `blcks-environment-picker`, and a metrics window always with
`blcks-metrics-window-picker`, side by side in the tab's control row.

| Rule                          | Detail                                                                                                                      |
| ----------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| always a dropdown             | never a button group or cards: how many environments or windows there are is not ours to assume, and three today are ten later |
| always the shared component   | it carries the label, the size and the element ids; a hand-written select repeats all three and drifts                      |
| one environment at a time     | a tab shows the data of the environment that is chosen, never of all of them at once, which would name no origin at all     |
| the state is shared too       | `ServiceEnvironmentChoice` holds it and `blcks-environment-scope` renders it, so a tab writes no picker logic of its own    |
| a history is the exception    | the activity log keeps the whole service as its default, because its own entries belong to no environment                   |
| a row of a form picks its own | `environment-entity-list-select` gives each row a `form-select`, for the "pick one" placeholder the shared picker lacks     |
| it scopes what is shown       | a picker is for a tab that reads one scope at a time; a scope that belongs to an _action_ goes in that action's menu        |

A server type is picked the same way, with `blcks-server-type-picker`: one `<select>`, its options
grouped under the provider they come from, wherever a server type is asked for - the deployment
wizard and the deploy dialog alike. How many types a provider offers is not ours to assume either.

## An action asks for its environment in its own menu

An action that works on one environment - taking an export, deploying a version - names the
environments in a dropdown on its own button. A control standing beside a button reads as filtering
what is on screen, and leaves the reader to guess that the two belong together. Choosing an entry
carries the action out, or states the plan it would carry out.

| Rule                        | Detail                                                                                                        |
| --------------------------- | --------------------------------------------------------------------------------------------------------------- |
| the menu is the choice      | no selection to make first and no state to remember; the entry that is pressed is the environment acted on    |
| a header names the question | `dropdown-header` says what the list is - "From environment", "To environment"                                |
| an entry that cannot run    | is shown and disabled, with the reason on the entry; hiding it sends the reader looking                       |
| what it costs is read late  | the environments are read when the menu opens, so a reader who never presses the button pays nothing          |
| a table below is unfiltered | the list a tab shows stays the whole history; the menu picks what the _next_ action does                      |
| one environment at a time   | an action that would touch several confirms them one by one, so each outcome is its own                       |

The theme carries bootstrap's dropdown layer but no popper, so a menu is opened by the component
and placed by css.

## A moment on a chart is drawn on the canvas and named in html

A metrics tab marks each rollout made inside the window with a dashed line across every chart, the
rollout marker of the glossary. The line is drawn by an inline chart.js plugin in
`shared/charts/chart-config.ts`, on the same grid every chart of the tab shares.

| Rule                       | Detail                                                                                                                         |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------- |
| the html twin is required  | a canvas line is invisible to a screen reader and to a test; the tab names each marker in a row above the charts, with a link  |
| the tooltip names it too   | the bucket a rollout fell in adds a line to its tooltip, so a reader hovering a step in a reading is told what made it         |
| outside the window is gone | a moment before the first bucket or after the last one is dropped, never clamped onto the edge of the chart                     |
| no dependency              | the plugin is forty lines; the annotation plugin would bring a bundle for the rest                                              |
| not a series colour        | a marker draws in `CHART_MARKER`, off every hue of the palette, so a rollout never reads as a reading                          |

## A view's tabs are registered, not written into its template

Which tabs a deployment's view carries depends on the type it rolled out, and which tabs a
service's view carries depends on its type and on what it can do. They are registered in one list
each, `deployment-tabs.ts` and `service-tabs.ts`, and both the tab bar and the child routes are
built from it, so a tab cannot exist in the bar without a route or the other way round.

Every bar is `blcks-tab-nav`: it draws the links and declares the active tab's help to the drawer.
A domain, an environment and a server carry a fixed set of tabs; their views hold a `TabEntry`
list beside the routes that match it, and pass that list to the same bar.

| Rule                             | Detail                                                                                                                                 |
| -------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| one list                         | the bar loops over it, the routes map over it; a condition in the shared template is the thing this replaces                           |
| every tab has help               | `help` names a catalog entry the way `label` does; the type makes it required, so a tab without one does not compile                   |
| `appliesTo` asks once            | a capability for a tab that depends on what the backend can do, the service type for a tab that renders that type's own                 |
| lazily loaded                    | a type's tab costs the deployments that do not carry it nothing                                                                        |
| the label comes from the catalog | a registration names a message, never a literal                                                                                        |
| an address that does not apply   | every tab has a route, matched before the deployment is read; the shell sends that reader to the first tab it carries                   |
| two gates, two moments           | a service tab gated on `types` is in the bar before the read lands, so a failed read can be left through it; one gated on a capability waits |
| one component per tab            | a tab two types render differently is one registration whose component switches on the type, because a route is built per entry         |
| a counterpart on the deployment  | every service tab that picks an environment has one in `deployment-tabs.ts`, with the environment named rather than picked              |

## Help is asked for, never shown

A page explains itself only when a reader asks. The help is a message like every other console
text: it lives in the catalog under the feature's `view.help`, `view.tabHelp` and `add.help`, and
renders in one drawer at the right edge of the shell, closed by default. Nothing sits between the
header and the tabs, so a view keeps its layout whether the help is open or not.

| Rule                                | Detail                                                                                                                                       |
| ----------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| one drawer                          | `blcks-help-drawer` in the app shell; a page declares its help to `HelpContext` and never renders it                                         |
| a view declares through its header  | `[help]` on `blcks-page-header` draws the `?` beside the title and sets the context; a header without help draws nothing and declares nothing |
| a tab declares through the bar      | `help` on the registration or the `TabEntry`; `blcks-tab-nav` sets the active tab's section and clears it when the view leaves               |
| a field explains itself in place    | `[help]` on a control opens a block under the label from its own `?`; it does not go through the drawer, because the reader's eye is on the field |
| the description stays               | one line, always visible, with the id `<for>-description` a control names in `aria-describedby`; `help` is for what one line cannot say      |
| the words are a `HelpText`          | a summary, paragraphs and glossary terms, wrapped in `help()` in the catalog; a term comes from `common.glossary`, so it cannot lack a definition |
| it opens when needed                | the `?` key on a page that declared help, and the **Help** link in the "deployed nowhere" sentence of `blcks-environment-scope`               |
| the reader's choice is kept         | one flag in local storage; the drawer stays open across views for a reader who keeps it open, and closed for everyone else                   |
| docked or over                      | above the xl breakpoint the drawer is a column beside the content; below it lies over the content with a backdrop, and Escape closes it      |
| never a `title`                     | a title attribute reaches no touch screen and no keyboard                                                                                    |
| reviewed as one set                 | `/stories/help` renders every help text in both locales, beside a live header and a live field                                               |

Help says why a thing exists, what it changes and what cannot be undone. It never repeats the
subtitle or what the screen already says. A service configuration option keeps its server-sent
`description`; a `help` on it is a follow-up that needs the controller to send it.

## A tab that reads an environment says when there is none

A service that was rolled out nowhere has no machine, no bucket, no repository and no key, so a tab
that reads one of those has nothing to show. It says so in its own words, and never through an
empty list, a blank card or a command that cannot work. `blcks-environment-scope` is that state.

| Rule                          | Detail                                                                                                                    |
| ----------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| the sentence replaces the tab | the picker and the content go with it; half a tab beside an explanation reads as a tab that is loading                    |
| unless the tab still holds    | `keepsContent` puts the sentence above the content, for the archives an undeployed service still has                      |
| a failed read is not this     | `ServiceEnvironmentChoice.failed` keeps an unanswered read from reading as "deployed nowhere"; the tab shows its own error |
| it waits for the answer       | the sentence is gated on `loaded`, so it never flashes before the environments are in                                     |
| the tab's own words           | "no repository to read", "nothing to export yet"; what is missing is what the reader came for, not a shared sentence      |

## A secret is hidden until the reader asks for it

A password, a key or any other credential is rendered with `blcks-secret-value`, never as plain
text. It shows a mask of a fixed width, a **Show** toggle and the copy action, and it copies the
secret while it is still hidden - which is what a reader wants most of the time.

The mask does not follow the length of the secret. A secret inside a command or a configuration
snippet stays in the snippet: it is copied as one block, and a masked word in the middle of a
command reads as part of the command.

## A status colour says activity, a health colour says wellbeing

A status is what the reconciliation jobs record: work outstanding (`pending`, amber), work
happening (`working`, yellow), work that cannot start before the entity above is ready (`waiting`,
the colour of work happening, because the rollout goes on as soon as the machine is ready), work
that failed (`error`, red) - or nothing to do. Health is
whether the thing answers. The two sit side by side everywhere, so they must not share a colour for
different reasons: a status with nothing to do is painted grey like `unknown`, and green is
health's alone. `TONE_COLORS` in `status-tone.ts` is the one place that decides this.

A deployment, a server and an environment call that quiet state `idle`, not `ok` - a word that promises a judgment
the colour withdraws.

## An entity is named the way a reader knows it

A service type addresses routes, endpoints and views, so it stays as it is wherever it identifies
something. Where it is only shown, it is rendered through the `serviceTypeLabel` pipe - always,
without exception - which says the same words the navigation does: `java-spring` as "Java Spring",
`postgresql-standalone` as "PostgreSQL".

| Rule                         | Detail                                                                                                                                                 |
| ---------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------- |
| never a raw type on screen   | lists, cards, wizard steps, editor subtitles: all of them pipe it. The id belongs in the url, not in the page                                          |
| one catalog                  | `common.serviceType`, keyed by the type; a type it has not learned yet renders as it arrived rather than as nothing                                    |
| server texts, console words  | the wizard, editor, steps, containers and options arrive in English and render through `localizeConfiguration`                                         |
| a title is the kind and name  | each entity view is titled that way: "PostgreSQL service orders", "Deployment of checkout in default", "Server …"; one catalog `title` for each kind, and a subtitle below it |
| the version is in the panel   | the overview panel names it, never the title; it is the configuration version, never something the type happens to number                              |

## A browser tab names the page

Each browser tab reads "<page> - Solidblocks"; the landing page reads "Solidblocks" alone.
`shared/page-title` holds the mechanism.

| Rule                          | Detail                                                                                                     |
| ----------------------------- | ---------------------------------------------------------------------------------------------------------- |
| a route names its page        | `data: pageTitle((t) => t.messages()....title)`; `PageTitleStrategy` takes the deepest route that has one  |
| a view names its entity       | `usePageTitle(() => this.title())` in the constructor, with the heading of the view; empty while it loads |
| the page first                | a tab shows few characters, so the page comes before the product and no tab name is added                 |
| the heading and the tab agree | an entity view gives the tab the title of its heading; only an older version adds its number              |
| the locale is followed        | both read the catalog signals, so a switch of the locale renames the tab without a navigation             |

## A dialog is the shared modal, a menu takes the keyboard

Every confirmation and every add-item form renders through `blcks-modal`, and every menu the
console opens itself carries `blcksMenuKeyboard` on the element that holds its entries. Bootstrap's
scripts are not loaded, so what those two do is what the reader gets.

| Rule                        | Detail                                                                                                                                       |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| the host decides on closing | the dialog emits `closed`; the host sets `[dismissible]` false while a request is on its way, and Escape and the close button then do nothing |
| the focus is kept           | the dialog takes the focus when it opens, keeps Tab inside itself, and hands the focus back when it closes                                   |
| a menu answers to the keys  | the first entry is focused when the menu opens; the arrow keys, Home and End walk the entries, disabled ones skipped                         |
| a withdrawn entry says why  | the reason stands in the entry as text, never in a `title` alone - a title reaches no touch screen                                           |
| a step says what is missing | a wizard step that does not pass marks its controls touched on Continue, and so does an editor on Save; a step of choices names the choice it still needs; the button is not disabled without a word |

## Markdown pages: the welcome dialog, the tutorial and the imprint

The welcome dialog, the tutorial page and the imprint page show a markdown file from
`public/content/`, one file for each locale: `welcome/welcome.<locale>.md`,
`tutorial/wuphf.<locale>.md` and `legal/imprint.<locale>.md`. The folder is not named like a route,
because a static folder hides the route of the same name on a reload. `shared/markdown/` loads and
renders them.

The imprint at `/imprint` has no guard, because each visitor must reach it. The landing page links to
it below its cards.

| Rule                           | Detail                                                                                                                                                  |
| ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------- |
| the text is a file per locale  | the first `# heading` is the title; a locale without a file shows the English file                                                                      |
| basic markdown only            | `marked` renders it; `[innerHTML]` sanitizes the result; an external link opens a new tab, and a link into the console (`/cli`) goes through the router |
| help bodies are markdown too   | the `body` paragraphs of a help text render through `blcks-markdown-text`: plain at once, as markdown when `marked` has loaded                          |
| a link to a file downloads it  | the link gets `download`, and the router does not take it                                                                                               |
| a host can differ per build    | `{{downloadBaseUrl}}` is replaced with `environment.cliDownloadBaseUrl`, the static host of the CLI binaries and the example archive                    |
| welcome: close is per login    | Close, Escape and the close button store the `auth_time` of the login in local storage; the next login shows it again                                   |
| welcome: do not show again     | `blcks_welcome_dismissed=<WELCOME_VERSION>` for one year; the cookie is per browser, not per account                                                    |
| welcome: a new text shows      | increase `WELCOME_VERSION` in `welcome-state.ts` when the text changes; each reader who dismissed an older version then sees the new text one time      |
| it stays out of the first load | the shell imports the welcome dialog only when it will open, and `marked` loads only when a text is rendered                                            |

## An unknown address and a missing chunk still show a page

| Rule                       | Detail                                                                                                     |
| -------------------------- | ---------------------------------------------------------------------------------------------------------- |
| an unknown address         | the last route, `**`, shows `NotFound` with a link to `/`; without it the shell stays empty                |
| a chunk that does not load | `ChunkLoadErrorHandler` reloads the page one time, because after a deployment the old chunk names are gone |
| a reload does not loop     | a second chunk-load error within 30 seconds goes to the default handler                                    |
| a clipboard that refuses   | the copy button selects the text, as it does without a clipboard api                                       |

## The console works at a phone width

The reference width is 360 px. At this width each page can be read and each action can be reached.

| Rule                        | Detail                                                                                                                                  |
| --------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| docked or over              | from the lg breakpoint up the side bar is a column beside the content; below it, the side bar lies over the content with a backdrop     |
| a top bar holds the toggle  | below lg only; the toggle has `aria-expanded` and `aria-controls`, and its label says "Open" or "Close the navigation"                  |
| it closes without a search  | a navigation, a click on a link, the backdrop and Escape close the side bar; the help drawer closes it too, so only one lies over       |
| a closed side bar is hidden | `visibility: hidden` and not only moved away, so it takes no focus; it takes the focus when it opens and gives it back to the toggle     |
| the height is `100dvh`      | the shell and the two overlays; `100vh` goes below the bar of a phone browser and hides the logout, which is only in the side bar        |
| a table scrolls in its card | the card of a table is `card table-responsive`, so a wide table scrolls sideways in the card and the page does not                      |

The metrics charts and the service editor are usable at 360 px, but they have no layout of their own for it.

## The chat widget is loaded once, from the shell

The Tawk.to chat shows on every page, signed in or not. `ChatWidget` (`src/app/chat/`) adds Tawk's embed script after
the first render, one time, with the ids from `environment.tawk`; `null` turns the chat off. The script is added from
the bundle, because the console carries no inline script. No user data goes to Tawk.

## A page names its rows and its exits the same way

| Rule                              | Detail                                                                                                                       |
| --------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| a row's name is one link          | `<a class="font-mono fw-semibold text-decoration-none">` in a plain `<td>`, in every list and every overview section          |
| an empty value                    | renders as `-`, everywhere                                                                                                    |
| a tab is as wide as its view      | every view shell and every tab is `page page-full`; only a standalone page, such as the CLI page, stays `page`               |
| a create page has one cancel      | `× Cancel` in the page header, the way the wizards and the editor have it; nothing beside the submit button                   |
| creating lands on the created     | the domain, the environment, the service and the deployment each open the entity they made - the rule the editor's save follows |
| a chooser is a step to go back to | the service wizard's cancel drops the chosen type and shows the type chooser again; only the chooser's own cancel leaves      |

## Editing returns to what was edited

Leaving an editor puts the reader back on the entity they were editing, saved or cancelled. A list
or the home page makes them find it again and hides whether the change landed.

| Rule                          | Detail                                                                                                                       |
| ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| save returns to the entity    | the view of the service that was edited, never `/home` and never the type's list                                             |
| cancel goes to the same place | the back link, the cancel button and the footer cancel all use one route                                                     |
| one route, computed once      | the editor holds it as a signal the template binds, so the exits cannot drift apart                                          |
| the type comes from the data  | the loaded service names its own type; the host's `expectedType` and the route's `serviceType` stand in until the read lands |
| nowhere to return to          | only a route that cannot name the entity falls back to `/home`                                                               |

## Rules

- **Set the error signal in every error branch.** A `loaded` flag alone cannot tell a failed call
  from an empty one.
- **A failed poll tick sets `error`; polling continues.** `poll()` does this; a hand-written `timer`
  chain needs a `catchError` inside the `switchMap`.
- **The error text names what failed.** Each feature has its own `errorText` key;
  `common.list.errorText` is the list shell's fallback only.
- **A repeated request must not land out of order.** `load()` does not cancel, `loadOn` does. Where
  two reads write the same place - a log's page and its live tail - put both through one
  `switchMap`.
- **Do not request the same entity twice.** A tab reads its view's store.
- **A control that fetches renders the same three states.** The `dynamic-form` controls own theirs
  inline: they sit inside a field, whose spacing they set themselves, and the wrapper has no say.
- **An error that leaves the content up stays inline.** The logs tab shows a failed live tick over
  the lines it already has, so its alert is not the wrapper's, which replaces what it guards.
- **Chrome is exempt.** The sign-in state behind the sidebar renders a failed `whoami` as signed
  out, on purpose.

## Reviewing the console

What to look at when the console is reviewed as a whole, rather than one change at a time. The
`frontend-review` skill runs this list and holds the commands that find each surface. Read the
lists together and the views together: the inconsistency is between them, not inside one of them.

**Buttons.** Every action is in the one place its surface keeps for it, and carries the colour its
meaning has. Look for an action in a tab body or a summary panel, a second group in one view, a
group without `role="group"` or its `view.actions` label, an action hidden rather than shown
disabled with its reason, and a filled button among outlined neighbours outside a dialog.

**Remote calls.** Every read goes through a `shared/load.ts` helper and renders all three states;
every mutation has an error branch that carries the backend's messages. Look for a bare
`subscribe({ next })` that fills a value signal, an error branch that only logs, a template that
draws the answer with no error alert, a feature that falls back to `common.list.errorText` instead
of naming what failed, and a `submitting` flag the error branch leaves set.

**Entity lists.** Compare the column sets: one field has one heading, one position and one pipe in
every list that shows it. Check the shell, the row link, `pagedList`, the count from `total()`, the
reset on a filter change, the `serviceTypeLabel` pipe and the `-` for an empty value.

**Entity views.** Compare them the same way: a field in a different place, a different word for one
state, a panel one view has and its neighbour does not. Check the overview panel, the store on the
component, the chrome that stays up when the entity fails, the registered tabs, the shared pickers,
the sentence for no environment, the hidden secret and the editor's return route.

**Help.** Every entity view passes `[help]` to its header and every tab names one; a field whose
description grew past one line is a field that wants `help`. Look for a help text that repeats the
subtitle, names a term `common.glossary` does not define, or describes an action the screen does
not offer.

**Phone width.** Look at each list and each view at 360 px. Look for a page that scrolls sideways,
a table whose card is not `table-responsive`, an action that is below the screen, and an overlay
with a height in `vh`.

**Spacings** Compare used spacings across all views and lists for inconsistent usage or widths

**Simplifications** Review code for deduplication potential

A stale rule in this document is itself a finding. Where the console is right and the document is
behind it, the document is what changes.

## Related

- [CODE.md](CODE.md#frontend-patterns) - why the frontend sends ids, never names
- [GLOSSARY.md](../GLOSSARY.md) - the words for the entities a page shows
- `.claude/skills/frontend-review` - the skill that reviews the console against this document
