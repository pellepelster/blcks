import { Component, inject } from '@angular/core';

import { PageMetrics } from '../../pages/page-metrics/page-metrics';
import { ServiceMetrics } from './service-metrics';
import { ServiceStore } from '../service-store';

/** The type whose readings are its traffic rather than a machine's. */
const PAGES = 'pages';

/**
 * The "Metrics" tab of a service's view. A page is served out of its bucket through the ingress
 * and is read for its traffic; every other type runs on a machine, whose readings are what the
 * shared {@link ServiceMetrics} draws. One registration in `service-tabs.ts`, so this renders
 * whichever the service is of - and is the one place both chart components are imported from,
 * which keeps chart.js inside this lazy chunk.
 */
@Component({
  selector: 'blcks-service-metrics-tab',
  imports: [PageMetrics, ServiceMetrics],
  template: `
    @if (store.type === PAGES) {
      <blcks-page-metrics />
    } @else {
      <blcks-service-metrics [serviceType]="store.type" />
    }
  `,
})
export class ServiceMetricsTab {
  protected readonly PAGES = PAGES;
  protected readonly store = inject(ServiceStore);
}
