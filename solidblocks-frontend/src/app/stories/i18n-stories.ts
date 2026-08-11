import { Component, computed, inject } from '@angular/core';

import { LOCALES, type Locale, type PluralForms, Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';

interface PluralRow {
  key: string;
  forms: PluralForms;
}

const COUNTS = [0, 1, 2, 5, 1337];

/**
 * Visual story page for the translation catalog: every page-header subtitle in the
 * current slice, the plural forms across a spread of counts, and a locale switch.
 * Switching re-renders in place — that is the property the design turns on, so the
 * Playwright spec asserts the page was never reloaded.
 */
@Component({
  selector: 'blcks-i18n-stories',
  imports: [PageHeader],
  template: `
    <div class="container py-4" style="max-width: 64rem">
      <h1 class="h4 mb-1">Translations</h1>
      <p class="text-muted mb-4">
        Catalog in <span class="font-mono">src/app/i18n/messages.&lt;locale&gt;.ts</span>. Keys are
        TypeScript, so a locale missing a key fails the build.
      </p>

      <section data-story="switch" class="mb-5">
        <h2 class="h5 mb-3">Locale</h2>
        <div class="d-flex align-items-center gap-2">
          @for (locale of locales; track locale) {
            <button
              type="button"
              class="btn btn-sm"
              [class.btn-primary]="active() === locale"
              [class.btn-outline-secondary]="active() !== locale"
              [attr.data-locale]="locale"
              (click)="switchTo(locale)"
            >
              {{ locale }}
            </button>
          }
          <span class="label-mono ms-2"
            >active: <code data-active-locale>{{ active() }}</code></span
          >
        </div>
      </section>

      <section data-story="subtitles" class="mb-5">
        <h2 class="h5 mb-3">Page-header subtitles</h2>
        @for (subtitle of subtitles(); track subtitle.key) {
          <div class="mb-3">
            <div class="label-mono small">{{ subtitle.key }}</div>
            <blcks-page-header [title]="subtitle.title" [subtitle]="subtitle.text" />
          </div>
        }
      </section>

      <section data-story="plurals">
        <h2 class="h5 mb-3">Plural forms</h2>
        <div class="card overflow-hidden">
          <table class="table table-hover align-middle mb-0">
            <thead>
              <tr>
                <th>Key</th>
                @for (count of counts; track count) {
                  <th>{{ count }}</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (row of plurals(); track row.key) {
                <tr [attr.data-plural]="row.key">
                  <td class="label-mono">{{ row.key }}</td>
                  @for (count of counts; track count) {
                    <td>{{ format(row.forms, count) }}</td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>
    </div>
  `,
})
export class I18nStories {
  private readonly translations = inject(Translations);

  protected readonly locales = LOCALES;
  protected readonly counts = COUNTS;
  protected readonly active = this.translations.locale;

  protected readonly subtitles = computed(() => {
    const messages = this.translations.messages();
    return [
      { key: 'servers.add.subtitle', title: 'Add server', text: messages.servers.add.subtitle },
      {
        key: 'deployments.wizard.subtitle',
        title: 'New deployment',
        text: messages.deployments.wizard.subtitle,
      },
      { key: 'domains.view.subtitle', title: 'example.com', text: messages.domains.view.subtitle },
      { key: 'pages.view.subtitle', title: 'my-site', text: messages.pages.view.subtitle },
      {
        key: 'services.wizard.subtitle',
        title: 'Create service',
        text: messages.services.wizard.subtitle,
      },
    ];
  });

  protected readonly plurals = computed<PluralRow[]>(() => {
    const messages = this.translations.messages();
    return [
      { key: 'activityLog.list.count', forms: messages.activityLog.list.count },
      { key: 'deployments.list.count', forms: messages.deployments.list.count },
      { key: 'domains.list.count', forms: messages.domains.list.count },
      { key: 'pages.list.count', forms: messages.pages.list.count },
      { key: 'servers.list.count', forms: messages.servers.list.count },
      { key: 'services.listOverview.count', forms: messages.services.listOverview.count },
    ];
  });

  protected switchTo(locale: Locale): void {
    this.translations.setLocale(locale);
  }

  protected format(forms: PluralForms, count: number): string {
    return this.translations.plural(forms, count);
  }
}
