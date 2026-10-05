export type StatusTone = 'running' | 'provisioning' | 'degraded' | 'failed' | 'stopped';

export type EntityStatusTone = 'ok' | 'pending' | 'working' | 'waiting' | 'error' | 'unknown';

const TONE_COLORS: Record<EntityStatusTone, StatusTone> = {
  ok: 'stopped',
  pending: 'degraded',
  working: 'provisioning',
  waiting: 'provisioning',
  error: 'failed',
  unknown: 'stopped',
};

const HEALTH_TONES: Record<string, StatusTone> = {
  healthy: 'running',
  unhealthy: 'failed',
  unknown: 'stopped',
  not_checked: 'stopped',
  OK: 'running',
  MISSING: 'failed',
  MISMATCH: 'failed',
};

export function statusTone(tone: string): StatusTone {
  return TONE_COLORS[tone as EntityStatusTone] ?? 'stopped';
}

export function healthTone(health: string): StatusTone {
  return HEALTH_TONES[health] ?? 'stopped';
}
