/**
 * The theme's semantic status tones (see `$status-colors` in the blcks-theme
 * package's components.scss): each tone has a pill class (`status-<tone>`) and a
 * text color class (`status-text-<tone>`).
 */
export type StatusTone = 'running' | 'provisioning' | 'failed' | 'stopped';

const STATUS_TONES: Record<string, StatusTone> = {
  ok: 'running',
  working: 'provisioning',
  pending: 'provisioning',
  error: 'failed',
  unknown: 'stopped',
};

const HEALTH_TONES: Record<string, StatusTone> = {
  healthy: 'running',
  unhealthy: 'failed',
  unknown: 'stopped',
  // per-DNS-entry health on the domain verify tab
  OK: 'running',
  MISSING: 'failed',
  MISMATCH: 'failed',
};

/** Tone for an entity status value; unmapped values fall back to `stopped`. */
export function statusTone(status: string): StatusTone {
  return STATUS_TONES[status] ?? 'stopped';
}

/** Tone for an entity health value; unmapped values fall back to `stopped`. */
export function healthTone(health: string): StatusTone {
  return HEALTH_TONES[health] ?? 'stopped';
}
