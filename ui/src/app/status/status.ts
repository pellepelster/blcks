import { Component, computed, inject } from '@angular/core';

import { Health } from '../health/health';
import { ModuleHealth } from '../module-health/module-health';
import { PageHeader } from '../page-header/page-header';

const SUMMARIES = {
  healthy: 'All nodes are connected as expected.',
  degraded: 'The cluster works, but some nodes or connections are down.',
  unavailable: 'Changes are not possible, because there is no reachable leader or majority.',
};

@Component({
  selector: 'blcks-status',
  imports: [ModuleHealth, PageHeader],
  templateUrl: './status.html',
  styleUrl: './status.css',
})
export class Status {
  protected readonly health = inject(Health);

  protected readonly summary = computed(() => {
    const health = this.health.current();
    return health ? SUMMARIES[health.status] : '';
  });
}
