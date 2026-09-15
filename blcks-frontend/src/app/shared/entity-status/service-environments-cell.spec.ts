import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { ServiceEnvironmentStatusResponse } from '../../api';
import { ServiceEnvironmentsCell } from './service-environments-cell';

function environment(
  overrides: Partial<ServiceEnvironmentStatusResponse> = {},
): ServiceEnvironmentStatusResponse {
  return {
    deployment: 'dep-default',
    environment: { id: 'env-1', resourceId: 'env0000000001', name: 'default' },
    version: 3,
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    healthTimestamp: '2026-08-09T11:00:00Z',
    statusTimestamp: '2026-08-09T11:00:00Z',
    ...overrides,
  };
}

@Component({
  selector: 'blcks-test-host',
  imports: [ServiceEnvironmentsCell],
  template: `<table>
    <tbody>
      <tr>
        <td blcksServiceEnvironmentsCell [environments]="environments"></td>
      </tr>
    </tbody>
  </table>`,
})
class TestHost {
  environments: ServiceEnvironmentStatusResponse[] = [];
}

describe('ServiceEnvironmentsCell', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [TestHost] }).compileComponents();
  });

  function render(environments: ServiceEnvironmentStatusResponse[]): HTMLElement {
    const fixture = TestBed.createComponent(TestHost);
    fixture.componentInstance.environments = environments;
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function chips(el: HTMLElement): HTMLElement[] {
    return [...el.querySelectorAll<HTMLElement>('.env-chips .status')];
  }

  it('names every environment the service runs in', () => {
    const el = render([
      environment(),
      environment({
        deployment: 'dep-staging',
        environment: { id: 'env-2', resourceId: 'env0000000002', name: 'staging' },
      }),
    ]);

    expect(chips(el).map((chip) => chip.textContent?.trim())).toEqual(['default', 'staging']);
  });

  /** A row has no space for four values per environment, so the chip carries the worse of the two. */
  it('colours a chip by the worse of the status and the health', () => {
    const el = render([environment({ health: 'unhealthy' })]);

    expect(chips(el)[0].className).toContain('status-failed');
    expect(chips(el)[0].getAttribute('title')).toBe('v3 · idle · unhealthy');
  });

  it('colours a chip by the status where the health is the worse of the two', () => {
    const el = render([environment({ status: 'working', statusTone: 'working' })]);

    expect(chips(el)[0].className).toContain('status-provisioning');
  });

  /** Green is health's alone: a deployment with nothing to do and a healthy answer is green. */
  it('colours a chip by the health where the status has nothing to do', () => {
    const el = render([environment()]);

    expect(chips(el)[0].className).toContain('status-running');
  });

  /**
   * A type that takes no readings reports `not_checked`, which the backend tells apart from the
   * `unknown` of a check that ran and could not tell. With nothing to do either, the chip has
   * nothing to say and is grey - not the red of a reading that failed.
   */
  it('leaves a health nobody reads out of the colour', () => {
    const el = render([environment({ health: 'not_checked' })]);

    expect(chips(el)[0].className).toContain('status-stopped');
    expect(chips(el)[0].getAttribute('title')).toBe('v3 · idle · not checked');
  });

  it('colours a chip by the status where a health nobody reads sits beside work going on', () => {
    const el = render([
      environment({ health: 'not_checked', status: 'pending', statusTone: 'pending' }),
    ]);

    expect(chips(el)[0].className).toContain('status-degraded');
  });

  /**
   * A rollout blocked on its machine used to read `unknown` and grey, the same as a deployment
   * nothing ever reconciled. Now it says what it waits for, in the colour of work in flight.
   */
  it('shows a deployment that waits for its server as a rollout going on', () => {
    const el = render([
      environment({ status: 'waiting', statusTone: 'waiting', health: 'unknown' }),
    ]);

    expect(chips(el)[0].className).toContain('status-provisioning');
    expect(chips(el)[0].getAttribute('title')).toBe('v3 · waiting for server · unknown');
  });

  it('says a service runs nowhere rather than showing an empty cell', () => {
    const el = render([]);

    expect(el.textContent).toContain('Not deployed anywhere yet');
    expect(chips(el)).toHaveLength(0);
  });
});
