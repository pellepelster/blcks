import { EntityStatusTone } from './status-tone';
import { HealthColorPipe, StatusColorPipe } from './status-color.pipe';

describe('StatusColorPipe', () => {
  const pipe = new StatusColorPipe();

  it('maps every status tone to its text class', () => {
    // nothing to do is quiet, not green: green beside a health would read as a second one
    expect(pipe.transform('ok')).toBe('status-text-stopped');
    expect(pipe.transform('pending')).toBe('status-text-degraded');
    expect(pipe.transform('working')).toBe('status-text-provisioning');
    // a rollout blocked on the entity above is still a rollout, so it reads as work in flight
    expect(pipe.transform('waiting')).toBe('status-text-provisioning');
    expect(pipe.transform('error')).toBe('status-text-failed');
    expect(pipe.transform('unknown')).toBe('status-text-stopped');
  });

  it('falls back to stopped for a tone this build does not know', () => {
    expect(pipe.transform('surprise' as EntityStatusTone)).toBe('status-text-stopped');
  });

  it('falls back to stopped for a raw status value, which is not a tone', () => {
    expect(pipe.transform('missing' as EntityStatusTone)).toBe('status-text-stopped');
    expect(pipe.transform('created' as EntityStatusTone)).toBe('status-text-stopped');
  });
});

describe('HealthColorPipe', () => {
  const pipe = new HealthColorPipe();

  it('maps every health value to its tone text class', () => {
    expect(pipe.transform('healthy')).toBe('status-text-running');
    expect(pipe.transform('unhealthy')).toBe('status-text-failed');
    expect(pipe.transform('unknown')).toBe('status-text-stopped');
    expect(pipe.transform('OK')).toBe('status-text-running');
    expect(pipe.transform('MISSING')).toBe('status-text-failed');
    expect(pipe.transform('MISMATCH')).toBe('status-text-failed');
  });

  it('falls back to stopped for unmapped values', () => {
    expect(pipe.transform('surprise')).toBe('status-text-stopped');
  });
});
