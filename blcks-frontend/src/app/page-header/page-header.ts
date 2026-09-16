import { Component, DestroyRef, effect, inject, input } from '@angular/core';

import { HelpContext } from '../help/help-context';
import { type HelpText, Translations } from '../i18n';

/**
 * Standard page header: a title, an optional subtitle and the page's action bar in the
 * upper right, projected via `<ng-content>`. An entity view projects one `btn-group` that
 * holds every action on its entity; a view without actions projects nothing. See
 * FRONTEND.md, "A view's actions sit in one button bar".
 *
 * A page that has help passes it as [help]: the header draws the `?` toggle beside the title
 * and declares the text to the {@link HelpContext}, which the drawer in the app shell reads.
 * The header renders none of it, so the page keeps its layout whether the help is open or not.
 * A header without help declares nothing and draws no toggle.
 */
@Component({
  selector: 'blcks-page-header',
  templateUrl: './page-header.html',
})
export class PageHeader {
  protected readonly t = inject(Translations).messages;
  protected readonly context = inject(HelpContext);

  readonly title = input.required<string>();
  readonly subtitle = input('');
  /** What the help drawer says about this page; left out, the page has no help. */
  readonly help = input<HelpText | null>(null);

  constructor() {
    // Only a header that carries help writes the context: a tab pane that renders a header of
    // its own without help must not clear what the view's header declared.
    let declared: HelpText | null = null;
    effect(() => {
      const help = this.help();
      if (help) {
        declared = help;
        this.context.view.set(help);
      }
    });
    inject(DestroyRef).onDestroy(() => {
      if (declared && this.context.view() === declared) {
        this.context.view.set(null);
      }
    });
  }
}
