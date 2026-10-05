import { Component, computed, inject, signal } from '@angular/core';

import { PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHugoDeploymentHint } from '../../pages/page-publish/page-hugo-deployment-hint';
import { loadOn, RequestState } from '../../shared';
import { DeploymentStore } from '../deployment-store';

@Component({
  selector: 'blcks-deployment-publish-tab',
  imports: [PageHugoDeploymentHint, RequestState],
  template: `
    <div class="page page-full">
      <blcks-request-state
        [loading]="loading()"
        [error]="loadError()"
        [errorText]="t().pages.view.errorText"
      >
        @if (page(); as page) {
          <blcks-page-hugo-deployment-hint [page]="page" [environmentId]="environmentId()" />
        }
      </blcks-request-state>
    </div>
  `,
})
export class DeploymentPublishTab {
  protected readonly t = inject(Translations).messages;

  private readonly store = inject(DeploymentStore);
  private readonly pages = inject(PagesControllerService);

  protected readonly page = signal<PageResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  protected readonly environmentId = computed(
    () => this.store.deployment.value()?.environment.id ?? '',
  );

  private readonly pageId = computed(() => this.store.deployment.value()?.service.id ?? null);

  constructor() {
    loadOn(this.pageId, (id) => this.pages.getPage(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.page,
    });
  }
}
