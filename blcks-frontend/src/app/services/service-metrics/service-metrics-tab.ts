import { Component, inject } from '@angular/core';

import { PageResponse } from '../../api';
import { PageMetrics } from '../../pages/page-metrics/page-metrics';
import { ServiceMetrics } from './service-metrics';
import { ServiceStore } from '../service-store';

const PAGES = 'pages';

@Component({
  selector: 'blcks-service-metrics-tab',
  imports: [PageMetrics, ServiceMetrics],
  template: `
    @if (store.type === PAGES) {
      <blcks-page-metrics [page]="page()" />
    } @else {
      <blcks-service-metrics />
    }
  `,
})
export class ServiceMetricsTab {
  protected readonly PAGES = PAGES;
  protected readonly store = inject(ServiceStore);

  protected readonly page = () => this.store.service() as PageResponse | null;
}
