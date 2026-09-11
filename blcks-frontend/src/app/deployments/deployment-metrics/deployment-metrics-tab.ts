import { Component, computed, inject, signal } from '@angular/core';

import { PageResponse, PagesControllerService } from '../../api';
import { PageMetrics } from '../../pages/page-metrics/page-metrics';
import { loadOn } from '../../shared';
import { DeploymentStore } from '../deployment-store';
import { DeploymentMetrics, MetricsSource } from './deployment-metrics';

/** The type whose readings are its traffic rather than a machine's; see the service tab. */
const PAGES = 'pages';

/**
 * The "Metrics" tab of a deployment's own view.
 *
 * A rollout of a page is served out of its bucket through the ingress and is read for the traffic
 * of the one environment it is of; every other type runs on a machine, and the route names the
 * deployment, so {@link DeploymentMetrics} reads it without asking which environment.
 */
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

  /**
   * The route names the deployment, so this needs nothing the shell has to read first: what the
   * deployment can draw is asked about by its id.
   */
  protected readonly source: MetricsSource = { kind: 'deployment', deploymentId: this.store.id };

  protected readonly type = computed(() => this.store.deployment.value()?.service.type ?? null);

  /** The one environment this rollout is of; its traffic is what the page's charts draw. */
  protected readonly environmentId = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );

  protected readonly page = signal<PageResponse | null>(null);

  /** Only a page is read here, and only once the deployment said that is what it is of. */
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
