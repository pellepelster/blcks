export type HealthStatus = 'healthy' | 'degraded' | 'unavailable';

/** Response of `/v1/admin/health`, see `crates/http-api/src/endpoints/health/model.rs`. */
export interface HealthResponse {
  /** The one of the node that answers. */
  status: HealthStatus;
  /** All nodes of the cluster, as the node that answers last heard of them. */
  nodes: NodeStatus[];
}

export interface ModuleHealth {
  name: string;
  status: HealthStatus;
  /** Null if the module can not be turned off (MODULE-8). Nodes with an older version do not send it. */
  enabled?: boolean | null;
  /** Different for each module, and a text if it could not report its health. */
  details: unknown;
}

/** See `crates/http-api/src/endpoints/health/model.rs`. */
export interface NodeStatus {
  id: string;
  /** Whether it is the node that answers, which has just checked itself. */
  self: boolean;
  /** The worst one of its modules, null if the node never answered. */
  status: HealthStatus | null;
  /** By the key of the module, e.g. `cluster`, empty if the node never answered. */
  modules: Record<string, ModuleHealth>;
  age_seconds: number | null;
  /** The node that passed on the report, if it did not come directly. */
  via: string | null;
  /** Why there is no newer report. */
  error: string | null;
}

/** What the cluster module reports, see `crates/cluster/raft/src/health/network.rs`. */
export interface NetworkHealth {
  status: HealthStatus;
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
