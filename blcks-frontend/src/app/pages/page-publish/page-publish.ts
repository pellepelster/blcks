import { Component, computed, inject, signal } from '@angular/core';

import { PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { injectServiceStore } from '../../services/service-store';
import { PageHugoDeploymentHint } from './page-hugo-deployment-hint';

/** A way of publishing a page, rendered as a local sub tab of the publish tab. */
interface PublishVariant {
  id: string;
  label: string;
}

/**
 * "Publish" tab of the pages view: one sub tab per publish variant (currently
 * only hugo). The sub tabs are plain local state in the same visual style as
 * the view's tab navigation - deliberately not router children, so the url
 * stays /services/pages/:id/publish.
 */
@Component({
  selector: 'blcks-page-publish',
  imports: [PageHugoDeploymentHint, EnvironmentPicker],
  template: `
    <div class="page">
      @if (store.view.loading()) {
        <p class="text-muted">{{ t().common.loading }}</p>
      } @else if (store.view.error()) {
        <div class="alert alert-danger" role="alert">{{ t().pages.publish.errorText }}</div>
      } @else {
        <!-- the tab's own control, above the variants: every way of publishing writes to the
             bucket of one environment, so the choice belongs to the tab and not to a variant -->
        @if (choices().length > 0) {
          <div class="d-flex flex-wrap align-items-center gap-3 mb-3">
            <blcks-environment-picker
              [choices]="choices()"
              [selected]="environmentId()"
              (selectedChange)="selectEnvironment($event)"
            />
          </div>
        }

        <nav class="nav nav-underline tab-nav">
          @for (variant of variants; track variant.id) {
            <button
              type="button"
              class="nav-link"
              [class.active]="activeVariant() === variant.id"
              (click)="activeVariant.set(variant.id)"
            >
              {{ variant.label }}
            </button>
          }
        </nav>

        @switch (activeVariant()) {
          @case ('hugo') {
            <blcks-page-hugo-deployment-hint [page]="page()" [environmentId]="environmentId()" />
          }
        }
      }
    </div>
  `,
})
export class PagePublish {
  protected readonly t = inject(Translations).messages;

  protected readonly variants: PublishVariant[] = [{ id: 'hugo', label: 'Hugo' }];
  protected readonly activeVariant = signal(this.variants[0].id);

  /** The page the view shell already read; this tab asks for nothing of its own. */
  protected readonly store = injectServiceStore<PageResponse>();
  protected readonly page = this.store.service;

  protected readonly choices = computed(() =>
    (this.page()?.environments ?? []).map((entry) => ({
      environmentId: entry.environment.id,
      environmentName: entry.environment.name ?? entry.environment.id,
    })),
  );

  /** The environment the reader picked, or the first one until they pick another. */
  private readonly picked = signal<string | null>(null);

  protected readonly environmentId = computed(
    () => this.picked() ?? this.choices()[0]?.environmentId ?? '',
  );

  protected selectEnvironment(environmentId: string): void {
    this.picked.set(environmentId);
  }
}
