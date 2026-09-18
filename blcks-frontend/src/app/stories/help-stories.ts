import { Component, computed, DestroyRef, inject } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { Input } from '../dynamic-form/input/input';
import { HelpContext } from '../help/help-context';
import { type HelpText, LocaleSwitcher, Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { MarkdownText } from '../shared/markdown/markdown-text';

interface HelpRow {
  key: string;
  help: HelpText;
}

/** The shape every entity view's catalog block shares: its own help and one entry per tab. */
interface ViewHelp {
  help: HelpText;
  tabHelp: Record<string, HelpText>;
}

function viewRows(feature: string, view: ViewHelp): HelpRow[] {
  return [
    { key: `${feature}.view.help`, help: view.help },
    ...Object.entries(view.tabHelp).map(([tab, help]) => ({
      key: `${feature}.view.tabHelp.${tab}`,
      help,
    })),
  ];
}

/**
 * Visual story page for the help system: a live page header whose `?` opens the real drawer
 * in the shell, a field with an explanation behind its own `?`, and every help text of the
 * catalog side by side with its key, so the copy is reviewed as one set in both locales.
 *
 * The story declares a tab's help itself, the way `blcks-tab-nav` does for a view, so the
 * drawer shows both sections.
 */
@Component({
  selector: 'blcks-help-stories',
  imports: [PageHeader, LocaleSwitcher, Input, ReactiveFormsModule, MarkdownText],
  template: `
    <div class="container py-4" style="max-width: 64rem">
      <h1 class="h4 mb-1">Help</h1>
      <p class="text-muted mb-4">
        Catalog in <span class="font-mono">src/app/i18n/messages.&lt;locale&gt;.ts</span>, under
        each feature's <span class="font-mono">view.help</span>,
        <span class="font-mono">view.tabHelp</span> and <span class="font-mono">add.help</span>.
      </p>

      <section data-story="switch" class="mb-5">
        <h2 class="h5 mb-3">Locale</h2>
        <div class="d-flex align-items-center gap-2">
          <blcks-locale-switcher />
          <span class="label-mono ms-2"
            >active: <code data-active-locale>{{ active() }}</code></span
          >
        </div>
      </section>

      <section data-story="header" class="mb-5">
        <h2 class="h5 mb-3">A view with help</h2>
        <blcks-page-header
          title="orders"
          [subtitle]="t().common.tab.logs"
          [help]="t().services.view.help"
        />
      </section>

      <section data-story="field" class="mb-5">
        <h2 class="h5 mb-3">A field with help</h2>
        <blcks-input
          [label]="t().environments.add.label"
          [description]="t().environments.add.description"
          [help]="t().environments.add.help"
          field="name"
          [formControl]="name"
        />
      </section>

      <section data-story="texts">
        <h2 class="h5 mb-3">Every help text</h2>
        @for (row of rows(); track row.key) {
          <div class="card mb-3" [attr.data-help-key]="row.key">
            <div class="card-body">
              <div class="label-mono small mb-2">{{ row.key }}</div>
              <p class="fw-semibold">{{ row.help.summary }}</p>
              @if (row.help.body?.length) {
                <blcks-markdown-text [paragraphs]="row.help.body!" />
              }
              @if (row.help.terms?.length) {
                <div class="label-mono small">
                  {{ t().common.help.terms }}: {{ row.help.terms!.join(', ') }}
                </div>
              }
            </div>
          </div>
        }
      </section>
    </div>
  `,
})
export class HelpStories {
  private readonly translations = inject(Translations);
  private readonly context = inject(HelpContext);

  protected readonly t = this.translations.messages;
  protected readonly active = this.translations.locale;

  protected readonly name = new FormControl('');

  protected readonly rows = computed<HelpRow[]>(() => {
    const m = this.t();
    return [
      ...viewRows('services', m.services.view),
      ...viewRows('deployments', m.deployments.view),
      ...viewRows('environments', m.environments.view),
      ...viewRows('domains', m.domains.view),
      ...viewRows('servers', m.servers.view),
      { key: 'environments.add.help', help: m.environments.add.help },
      { key: 'domains.add.help', help: m.domains.add.help },
    ];
  });

  constructor() {
    // the section a tab bar would declare, so the drawer shows both parts
    this.context.tab.set({
      label: this.t().common.tab.logs,
      help: this.t().services.view.tabHelp.logs,
    });
    inject(DestroyRef).onDestroy(() => this.context.tab.set(null));
  }
}
