import { Component, computed, inject, signal } from '@angular/core';

import { PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHugoDeploymentHint } from '../../pages/page-publish/page-hugo-deployment-hint';
import { loadOn, RequestState } from '../../shared';
import { DeploymentStore } from '../deployment-store';

/**
 * The "Publish" tab of a page deployment's view: how content gets into the bucket of the one
 * environment this rollout is of.
 *
 * The same hint the service's own publish tab renders, with the environment named rather than
 * picked - a deployment runs in exactly one and its page says which, as in its log, metrics and
 * endpoints tabs. Which deployments carry this tab is stated once, in the registration; see
 * deployment-tabs.ts.
 */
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

  /** The one environment this rollout is of; the bucket and the keys belong to it. */
  protected readonly environmentId = computed(
    () => this.store.deployment.value()?.environment.id ?? '',
  );

  /** The page the rollout is of, named by the deployment the shell already read. */
  private readonly pageId = computed(() => this.store.deployment.value()?.service.id ?? null);

  constructor() {
    loadOn(this.pageId, (id) => this.pages.getPage(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.page,
    });
  }
}
