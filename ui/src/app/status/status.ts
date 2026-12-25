import { DecimalPipe } from '@angular/common';
import { Component, computed, inject } from '@angular/core';

import { Health } from '../health/health';
import { NodeHealth, Tone } from '../health/network-health';
import { PageHeader } from '../page-header/page-header';

const SUMMARIES = {
  healthy: 'All nodes are connected as expected.',
  degraded: 'The cluster works, but some nodes or connections are down.',
  unavailable: 'Changes are not possible, because there is no reachable leader or majority.',
};

@Component({
  selector: 'blcks-status',
  imports: [DecimalPipe, PageHeader],
  templateUrl: './status.html',
  styleUrl: './status.css',
})
export class Status {
  protected readonly health = inject(Health);

  protected readonly summary = computed(() => {
    const health = this.health.current();
    return health ? SUMMARIES[health.status] : '';
  });

  protected tone(node: NodeHealth): Tone {
    switch (node.reachability) {
      case 'self':
      case 'direct':
        return 'running';
      case 'indirect':
        return 'provisioning';
      case 'unreachable':
        return 'failed';
    }
  }

  protected reachabilityHint(node: NodeHealth): string {
    switch (node.reachability) {
      case 'self':
        return 'The node that serves this page';
      case 'direct':
        return 'Has answered over a direct connection';
      case 'indirect':
        return `Only connected to ${node.reachable_via.join(', ')}`;
      case 'unreachable':
        return node.error ?? '';
    }
  }
}
