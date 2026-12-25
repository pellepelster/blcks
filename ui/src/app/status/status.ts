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

interface NodeView {
  id: string;
  label: string;
  tone: Tone;
  /** Where the report comes from, or why there is none. */
  note: string;
  /** The node that serves this page. */
  self: boolean;
  modules: ModuleView[];
}

interface ModuleView {
  id: string;
  name: string;
  label: string;
  /** Not for old statuses, because the node already tells that they are not known. */
  problem: boolean;
  tone: Tone;
  facts: Fact[];
}

interface Fact {
  label: string;
  values: string[];
  /** Shown as a pill if there is one. */
  tone?: Tone;
  hint?: string;
}

@Component({
  selector: 'blcks-status',
  imports: [PageHeader],
  templateUrl: './status.html',
  styleUrl: './status.css',
})
export class Status {
  protected readonly health = inject(Health);

  protected readonly summary = computed(() => {
    const health = this.health.current();
    return health ? SUMMARIES[health.status] : '';
  });

  /** The nodes, with their modules, with their health. */
  protected readonly nodes = computed(() => {
    const reports = this.health.nodes();
    const network = new Map(this.health.current()?.nodes.map((node) => [node.id, node]));
    const ids = [...new Set([...network.keys(), ...reports.keys()])].sort();
    return ids.map((id) => nodeView(id, reports.get(id), network.get(id) ?? null));
  });
}

/** Null if the node is reachable as usual. */
function reachabilityProblem(node: NodeHealth): Pick<Fact, 'tone' | 'hint'> | null {
  switch (node.reachability) {
    case 'self':
    case 'direct':
      return null;
    case 'indirect':
      return { tone: 'provisioning', hint: `Only connected to ${node.reachable_via.join(', ')}` };
    case 'unreachable':
      return { tone: 'failed', hint: node.error ?? '' };
  }
}

function nodeView(
  id: string,
  status: NodeStatus | undefined,
  network: NodeHealth | null,
): NodeView {
  const self = status?.self ?? false;
  if (!status?.status) {
    const note = status?.error ?? 'not checked yet';
    // The node did not report it, but the network is known anyway.
    const cluster: ModuleView = {
      id: 'cluster',
      name: 'cluster',
      label: 'unknown',
      problem: false,
      tone: 'stopped',
      facts: network ? networkFacts(network) : [],
    };
    const modules = network ? [cluster] : [];
    return { id, label: 'unknown', tone: 'stopped', note, self, modules };
  }
  const modules = Object.entries(status.modules).map(([moduleId, module]) => ({
    id: moduleId,
    name: module.name,
    label: status.error ? `last known: ${module.status}` : module.status,
    problem: !status.error && module.status !== 'healthy',
    tone: status.error ? ('stopped' as const) : HEALTH_TONES[module.status],
    facts: [
      ...detailFacts(module.details),
      ...(moduleId === 'cluster' && network ? networkFacts(network) : []),
    ],
  }));
  const age = `${status.age_seconds ?? 0} s ago${status.via ? `, through ${status.via}` : ''}`;
  // The last report of a node that does not answer says nothing about its health now.
  if (status.error) {
    const note = `${status.error}, last known: ${status.status}, ${age}`;
    return { id, label: 'unknown', tone: 'stopped', note, self, modules };
  }
  return {
    id,
    label: status.status,
    tone: HEALTH_TONES[status.status],
    note: age,
    self,
    modules,
  };
}

/** Each module has different details, so only simple values are shown. */
function detailFacts(details: unknown): Fact[] {
  if (typeof details === 'string') {
    return [{ label: 'Reason', values: [details] }];
  }
  if (!details || typeof details !== 'object' || 'quorum' in details) {
    // The network is shown for the whole cluster, and by `networkFacts`.
    return [];
  }
  const entries = Object.entries(details).filter(([, value]) =>
    ['string', 'number', 'boolean'].includes(typeof value),
  );
  const values = new Map<string, unknown>(entries);
  return entries.flatMap(([key, value]) => detailFact(key, value, values) ?? []);
}

/**
 * The names of details end with their unit, if they have one. A free or used part is shown together
 * with its total, e.g. `disk_free_bytes` and `disk_total_bytes`. Null if another one includes it.
 */
function detailFact(key: string, value: unknown, all: Map<string, unknown>): Fact | null {
  const fact = (name: string, text: string) => ({
    label: name.replaceAll('_', ' '),
    values: [text],
  });
  if (typeof value === 'number' && key.endsWith('_bytes')) {
    const name = key.slice(0, -'_bytes'.length);
    const part = /^(.+)_(free|used)$/.exec(name);
    const total = part && all.get(`${part[1]}_total_bytes`);
    if (part && typeof total === 'number') {
      const unit = byteUnit(total);
      return fact(part[1], `${inUnit(value, unit)} of ${formatBytes(total)} ${part[2]}`);
    }
    const whole = /^(.+)_total$/.exec(name);
    if (
      whole &&
      ['free', 'used'].some((kind) => typeof all.get(`${whole[1]}_${kind}_bytes`) === 'number')
    ) {
      return null;
    }
    return fact(name, formatBytes(value));
  }
  if (typeof value === 'number' && key.endsWith('_percent')) {
    return fact(key.slice(0, -'_percent'.length), `${value.toFixed(1)} %`);
  }
  return fact(key, String(value));
}

const BYTE_UNITS = ['B', 'KiB', 'MiB', 'GiB', 'TiB', 'PiB'];

/** Index of the largest unit that is not larger than the value. */
function byteUnit(bytes: number): number {
  let unit = 0;
  while (bytes >= 1024 && unit < BYTE_UNITS.length - 1) {
    bytes /= 1024;
    unit++;
  }
  return unit;
}

function inUnit(bytes: number, unit: number): string {
  return unit ? (bytes / 1024 ** unit).toFixed(1) : String(bytes);
}

function formatBytes(bytes: number): string {
  const unit = byteUnit(bytes);
  return `${inUnit(bytes, unit)} ${BYTE_UNITS[unit]}`;
}

function networkFacts(node: NodeHealth): Fact[] {
  const facts: [string, string | number | null | undefined][] = [
    ['Role', node.raft?.role ?? (node.voter ? 'voter' : 'learner')],
    ['Term', node.raft?.term],
    ['Applied', node.raft?.last_applied],
    ['Behind', node.entries_behind],
    ['Round trip', node.round_trip_ms === null ? null : `${node.round_trip_ms.toFixed(1)} ms`],
  ];
  const connections = node.connections.map(
    ({ direction, remote_address }) =>
      `${direction === 'outgoing' ? 'to' : 'from'} ${remote_address}`,
  );
  const reachability: Fact = {
    label: 'Reachability',
    values: [node.reachability],
    ...reachabilityProblem(node),
  };
  return [
    // Always the same for the node that serves this page.
    ...(node.reachability === 'self' ? [] : [reachability]),
    { label: 'Address', values: [node.address ?? 'outgoing only'] },
    ...facts
      .filter(([, value]) => value !== null && value !== undefined)
      .map(([label, value]) => ({ label, values: [String(value)] })),
    ...(connections.length ? [{ label: 'Connections', values: connections }] : []),
  ];
}
