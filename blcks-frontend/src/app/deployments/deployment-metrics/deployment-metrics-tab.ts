import { Component, computed, inject, signal } from '@angular/core';

import { PageResponse, PagesControllerService } from '../../api';
import { PageMetrics } from '../../pages/page-metrics/page-metrics';
import { loadOn } from '../../shared';
import { DeploymentStore } from '../deployment-store';
import { DeploymentMetrics, MetricsSource } from './deployment-metrics';

const PAGES = 'pages';

@Component({
  selector: 'blcks-deployment-metrics-tab',
  imports: [DeploymentMetrics, PageMetrics],
  template: `
    @if (type() === PAGES) {
      <blcks-page-metrics [page]="page()" [environment]="environmentId()" />
    } @else {
      <blcks-deployment-metrics [source]="source" />
    }
  `,
})
export class DeploymentMetricsTab {
  private readonly store = inject(DeploymentStore);
  private readonly pages = inject(PagesControllerService);

  protected readonly PAGES = PAGES;

  protected readonly source: MetricsSource = { kind: 'deployment', deploymentId: this.store.id };

  protected readonly type = computed(() => this.store.deployment.value()?.service.type ?? null);

  protected readonly environmentId = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );

  protected readonly page = signal<PageResponse | null>(null);

  private readonly pageId = computed(() =>
    this.type() === PAGES ? (this.store.deployment.value()?.service.id ?? null) : null,
  );

  constructor() {
    loadOn(this.pageId, (id) => this.pages.getPage(id), {
      loading: signal(false),
      error: signal(false),
      value: this.page,
    });
  }
}
