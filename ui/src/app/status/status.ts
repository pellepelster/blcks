import { DecimalPipe } from '@angular/common';
import { Component, computed, inject } from '@angular/core';

import { Health } from '../health/health';
import { HealthStatus, NodeHealth, NodeStatus, Tone } from '../health/network-health';
import { PageHeader } from '../page-header/page-header';

const SUMMARIES = {
  healthy: 'All nodes are connected as expected.',
  degraded: 'The cluster works, but some nodes or connections are down.',
  unavailable: 'Changes are not possible, because there is no reachable leader or majority.',
};

const HEALTH_TONES: Record<HealthStatus, Tone> = {
  healthy: 'running',
  degraded: 'degraded',
  unavailable: 'failed',
};

/** The health of a node, as it is shown in the table. */
interface HealthView {
  label: string;
  tone: Tone;
  hint: string;
  /** Modules that do not work as expected. */
  problems: { id: string; status: HealthStatus; tone: Tone }[];
}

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

  protected readonly nodeHealth = computed(() => {
    const nodes = [...this.health.nodes().values()];
    return new Map(nodes.map((node) => [node.id, healthView(node)]));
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

function healthView({ report, age_seconds, via, error }: NodeStatus): HealthView {
  const age = `${age_seconds ?? 0} s ago${via ? `, through ${via}` : ''}`;
  // The last report of a node that does not answer says nothing about its health now.
  if (!report || error) {
    const last = report ? `. Last known: ${report.status}, ${age}` : '';
    return {
      label: 'unknown',
      tone: 'stopped',
      hint: `${error ?? 'no report'}${last}`,
      problems: [],
    };
  }
  const problems = Object.entries(report.modules)
    .filter(([, module]) => module.status !== 'healthy')
    .map(([id, { status }]) => ({ id, status, tone: HEALTH_TONES[status] }));
  return {
    label: report.status,
    tone: HEALTH_TONES[report.status],
    hint: `Reported ${age}`,
    problems,
  };
}
