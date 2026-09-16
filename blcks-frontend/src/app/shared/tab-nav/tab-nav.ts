import { Component, DestroyRef, effect, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  ActivatedRoute,
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
} from '@angular/router';
import { filter, map, startWith } from 'rxjs';

import { HelpContext, type TabHelp } from '../../help/help-context';
import { type HelpText, type Messages, Translations } from '../../i18n';

/**
 * One tab of an entity view, as its bar needs it: where it sits, what it is called and what it
 * explains. The service and deployment registrations carry more - what renders the tab and who
 * has it - and satisfy this by shape; the views with a fixed set of tabs write a list of these.
 */
export interface TabEntry {
  /** The segment under the view's route; also what the bar links to. */
  readonly path: string;
  /** The tab's name, read from the catalog rather than written here. */
  readonly label: (messages: Messages) => string;
  /** What the help drawer says about the tab, read from the catalog; every tab has one. */
  readonly help: (messages: Messages) => HelpText;
}

/**
 * The tab bar of an entity view. It draws one underlined link per entry, relative to the view's
 * route, and declares the active tab's help to the {@link HelpContext}, so the drawer's section
 * follows the tab without a click. It clears that section when the view leaves.
 *
 * The active tab is the child route of the view, read after each navigation; the bar renders
 * inside the view, so the `ActivatedRoute` it injects is the view's own.
 */
@Component({
  selector: 'blcks-tab-nav',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <nav class="nav nav-underline tab-nav">
      @for (tab of tabs(); track tab.path) {
        <a class="nav-link" [routerLink]="tab.path" routerLinkActive="active">{{
          tab.label(t())
        }}</a>
      }
    </nav>
  `,
})
export class TabNav {
  protected readonly t = inject(Translations).messages;
  private readonly context = inject(HelpContext);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly tabs = input.required<readonly TabEntry[]>();

  /** The path of the tab whose route is active; null between views and for an unknown one. */
  private readonly activePath = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      startWith(null),
      map(() => this.route.snapshot.firstChild?.routeConfig?.path ?? null),
    ),
    { initialValue: null },
  );

  constructor() {
    let declared: TabHelp | null = null;
    effect(() => {
      const path = this.activePath();
      const messages = this.t();
      const tab = this.tabs().find((entry) => entry.path === path);
      declared = tab ? { label: tab.label(messages), help: tab.help(messages) } : null;
      this.context.tab.set(declared);
    });
    // only what this bar declared: a bar that follows must not lose what it just set
    inject(DestroyRef).onDestroy(() => {
      if (declared && this.context.tab() === declared) {
        this.context.tab.set(null);
      }
    });
  }
}
