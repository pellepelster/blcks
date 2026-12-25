/** Response of `/v1/health/cluster`, see `crates/base/core/src/registry.rs`. */
export interface ClusterModuleHealth {
  name: string;
  status: NetworkHealth['status'];
  /** Not the network if the module could not report its health. */
  details: NetworkHealth | string;
}

/** What the cluster module reports, see `crates/modules/cluster/src/health.rs`. */
export interface NetworkHealth {
  status: 'healthy' | 'degraded' | 'unavailable';
  node_id: string;
  cluster_id: string | null;
  leader: string | null;
  quorum: { voters: number; reachable_voters: number; available: boolean };
  nodes: NodeHealth[];
}

export interface NodeHealth {
  id: string;
  address: string | null;
  voter: boolean;
  reachability: 'self' | 'direct' | 'indirect' | 'unreachable';
  reachable_via: string[];
  connections: ConnectionHealth[];
  round_trip_ms: number | null;
  error: string | null;
  raft: RaftHealth | null;
  entries_behind: number | null;
}

export interface ConnectionHealth {
  direction: 'outgoing' | 'incoming';
  remote_address: string;
  connected_seconds: number;
}

export interface RaftHealth {
  role: string;
  term: number;
  leader: string | null;
  last_log_index: number | null;
  last_applied: number | null;
  connected_to: string[];
}

/** Colors of the theme's status pills. */
export type Tone = 'running' | 'provisioning' | 'degraded' | 'failed' | 'stopped';
