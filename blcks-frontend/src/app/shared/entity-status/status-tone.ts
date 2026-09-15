/**
 * The theme's semantic status tones (see `$status-colors` in the blcks-theme
 * package's components.scss): each tone has a pill class (`status-<tone>`) and a
 * text color class (`status-text-<tone>`).
 */
export type StatusTone = 'running' | 'provisioning' | 'degraded' | 'failed' | 'stopped';

/**
 * The classification the backend ships next to a status, as `statusTone` (see
 * `StatusTone.kt`). Status values themselves are per entity - a domain is `missing`,
 * a tenant is `pending` - so the frontend deliberately does not know them: it colors
 * by the tone and leaves the value to the label pipe. Adding an entity status is then
 * an i18n entry, never a color decision made twice.
 */
export type EntityStatusTone = 'ok' | 'pending' | 'working' | 'waiting' | 'error' | 'unknown';

/**
 * A status colour says whether work is going on, a health colour says whether the thing answers.
 * So `ok` - the diff found nothing to do - is as quiet as `unknown`: painted green it read as a
 * second health, beside the real one, saying the same thing for a different reason.
 */
const TONE_COLORS: Record<EntityStatusTone, StatusTone> = {
  ok: 'stopped',
  // work outstanding, nothing doing it yet - apart from the amber of work in flight
  pending: 'degraded',
  working: 'provisioning',
  // the entity above has not reconciled yet, so the rollout cannot start: still a rollout in
  // flight, not trouble of this entity's own, so it shares the colour of work being done
  waiting: 'provisioning',
  error: 'failed',
  unknown: 'stopped',
};

const HEALTH_TONES: Record<string, StatusTone> = {
  healthy: 'running',
  unhealthy: 'failed',
  unknown: 'stopped',
  // the type takes no readings at all; the backend tells the two apart, see `reportedHealth`
  not_checked: 'stopped',
  // per-DNS-entry health on the domain verify tab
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
