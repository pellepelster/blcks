import { Component, DestroyRef, effect, inject, input } from '@angular/core';

import { HelpContext } from '../help/help-context';
import { type HelpText, Translations } from '../i18n';

@Component({
  selector: 'blcks-page-header',
  templateUrl: './page-header.html',
})
export class PageHeader {
  protected readonly t = inject(Translations).messages;
  protected readonly context = inject(HelpContext);

  readonly title = input.required<string>();
  readonly subtitle = input('');
  readonly help = input<HelpText | null>(null);

  constructor() {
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
