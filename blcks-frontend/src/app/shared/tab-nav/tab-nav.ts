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

export interface TabEntry {
  readonly path: string;
  readonly label: (messages: Messages) => string;
  readonly help: (messages: Messages) => HelpText;
}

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
    inject(DestroyRef).onDestroy(() => {
      if (declared && this.context.tab() === declared) {
        this.context.tab.set(null);
      }
    });
  }
}
