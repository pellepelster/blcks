import { TestBed } from '@angular/core/testing';

import { EntityStatus } from './entity-status';
import { EntityStatusTone } from './status-tone';

describe('EntityStatus', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EntityStatus],
    }).compileComponents();
  });

  function createEntityStatus(inputs: {
    status: string;
    statusTone: EntityStatusTone;
    health: string;
    statusTimestamp?: string;
    healthTimestamp?: string;
  }) {
    const fixture = TestBed.createComponent(EntityStatus);
    fixture.componentRef.setInput('status', inputs.status);
    fixture.componentRef.setInput('statusTone', inputs.statusTone);
    fixture.componentRef.setInput('health', inputs.health);
    fixture.componentRef.setInput('statusTimestamp', inputs.statusTimestamp);
    fixture.componentRef.setInput('healthTimestamp', inputs.healthTimestamp);
    fixture.detectChanges();
    return fixture;
  }

  function pills(fixture: { nativeElement: HTMLElement }): HTMLElement[] {
    return Array.from(fixture.nativeElement.querySelectorAll<HTMLElement>('.status'));
  }

  it('renders status and health pills with mapped color classes', () => {
    const fixture = createEntityStatus({ status: 'ok', statusTone: 'ok', health: 'healthy' });
    const [status, health] = pills(fixture);

    expect(status.textContent).toContain('status: ok');
    expect(status.classList.contains('status')).toBe(true);
    expect(status.classList.contains('status-running')).toBe(true);
    expect(health.textContent).toContain('health: healthy');
    expect(health.classList.contains('status')).toBe(true);
    expect(health.classList.contains('status-running')).toBe(true);
  });

  it('colors by the tone, not by the status value it labels', () => {
    // A domain's `missing` and a tenant's `pending` share no vocabulary, only a tone.
    const applying = pills(
      createEntityStatus({ status: 'pending', statusTone: 'working', health: 'unhealthy' }),
    );
    expect(applying[0].textContent).toContain('status: pending');
    expect(applying[0].classList.contains('status-provisioning')).toBe(true);
    expect(applying[1].classList.contains('status-failed')).toBe(true);

    const failed = pills(
      createEntityStatus({ status: 'missing', statusTone: 'error', health: 'unhealthy' }),
    );
    expect(failed[0].textContent).toContain('status: missing');
    expect(failed[0].classList.contains('status-failed')).toBe(true);
  });

  it('falls back to the stopped style for unknown or unmapped values', () => {
    const unknown = pills(
      createEntityStatus({ status: 'unknown', statusTone: 'unknown', health: 'unknown' }),
    );
    expect(unknown[0].classList.contains('status-stopped')).toBe(true);
    expect(unknown[1].classList.contains('status-stopped')).toBe(true);

    const unmapped = pills(
      createEntityStatus({
        status: 'something-new',
        statusTone: 'something-new' as EntityStatusTone,
        health: 'weird',
      }),
    );
    expect(unmapped[0].classList.contains('status-stopped')).toBe(true);
    expect(unmapped[1].classList.contains('status-stopped')).toBe(true);
  });

  it('renders timestamps when provided and omits them otherwise', () => {
    const timestamp = '2026-07-03T10:00:00Z';
    const withTimestamps = createEntityStatus({
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
      statusTimestamp: timestamp,
      healthTimestamp: timestamp,
    });
    const rendered = Array.from(
      (withTimestamps.nativeElement as HTMLElement).querySelectorAll('small'),
    );
    expect(rendered.length).toBe(2);
    expect(rendered[0].textContent).toBe(new Date(timestamp).toLocaleString());

    const withoutTimestamps = createEntityStatus({
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
    });
    expect((withoutTimestamps.nativeElement as HTMLElement).querySelectorAll('small').length).toBe(
      0,
    );
  });

  it('pulses only the pill whose value changed and clears the pulse after the animation', () => {
    const fixture = createEntityStatus({ status: 'ok', statusTone: 'ok', health: 'healthy' });
    const [status, health] = pills(fixture);
    expect(status.classList.contains('status-pulse')).toBe(false);
    expect(health.classList.contains('status-pulse')).toBe(false);

    fixture.componentRef.setInput('status', 'error');
    fixture.detectChanges();
    expect(status.classList.contains('status-pulse')).toBe(true);
    expect(health.classList.contains('status-pulse')).toBe(false);

    status.dispatchEvent(new Event('animationend'));
    fixture.detectChanges();
    expect(status.classList.contains('status-pulse')).toBe(false);
  });

  it('does not pulse on the initial render or when values stay the same', () => {
    const fixture = createEntityStatus({ status: 'ok', statusTone: 'ok', health: 'healthy' });
    expect(pills(fixture).some((pill) => pill.classList.contains('status-pulse'))).toBe(false);

    fixture.componentRef.setInput('status', 'ok');
    fixture.componentRef.setInput('healthTimestamp', '2026-07-03T10:00:00Z');
    fixture.detectChanges();
    expect(pills(fixture).some((pill) => pill.classList.contains('status-pulse'))).toBe(false);
  });
});
