import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { EntityOverviewPanel } from './entity-overview-panel';

/** One environment of a service, as its deployment reports it. */
function row(overrides: Record<string, unknown> = {}) {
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

describe('EntityOverviewPanel', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EntityOverviewPanel],
      providers: [provideRouter([])],
    }).compileComponents();
  });

  function render(inputs: Record<string, unknown>): HTMLElement {
    const fixture = TestBed.createComponent(EntityOverviewPanel);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders all fields with status/health colored and metadata on a second line', () => {
    const el = render({
      name: 'example.com',
      created: '2026-08-09T10:00:00Z',
      updated: '2026-08-09T11:00:00Z',
      status: 'idle',
      statusTone: 'ok',
      health: 'healthy',
    });

    expect(el.textContent).toContain('example.com');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    // a status with nothing to do is quiet; the health beside it is the green one
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
    expect(el.querySelector('.status-text-running')?.textContent).toContain('healthy');
    // name/status/health on the first line, created/updated on the second
    const lines = el.querySelectorAll('.card-body > div');
    expect(lines).toHaveLength(2);
    // "Provisioner status", because the value is what the provisioner is doing to the entity
    expect(lines[0].textContent).toContain('Provisioner status');
    expect(lines[1].textContent).toContain('Created');
  });

  it('colors the status by its tone, not by the value it labels', () => {
    const el = render({ name: 'example.com', status: 'missing', statusTone: 'error' });
    expect(el.querySelector('.status-text-failed')?.textContent).toContain('missing');
  });

  it('falls back to the stopped color when no tone was sent alongside the status', () => {
    const el = render({ name: 'example.com', status: 'idle' });
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('idle');
  });

  it('shows a dash for a never-updated entity', () => {
    const el = render({ name: 'example.com', created: '2026-08-09T10:00:00Z' });
    expect(el.textContent).toContain('-');
  });

  it('hides metadata and status/health while not loaded', () => {
    const el = render({ name: 'example.com' });
    expect(el.textContent).not.toContain('Created');
    expect(el.textContent).not.toContain('Provisioner status');
    expect(el.textContent).not.toContain('Health');
  });

  it('carries no version cell unless one is given', () => {
    const el = render({ name: 'example.com', created: '2026-08-09T10:00:00Z' });
    expect(el.textContent).not.toContain('Version');
  });

  it('puts a version beside the name, version 0 included', () => {
    const el = render({ name: 'example.com', version: 0, created: '2026-08-09T10:00:00Z' });

    const first = el.querySelector('.card-body > div');
    expect(first?.textContent).toContain('Version');
    expect(first?.querySelectorAll('.font-mono')[1].textContent).toContain('0');
  });

  it('drops the updated cell for something that is written once', () => {
    const el = render({
      name: 'example.com',
      version: 2,
      created: '2026-08-09T10:00:00Z',
      showUpdated: false,
    });

    expect(el.textContent).toContain('Created');
    expect(el.textContent).not.toContain('Updated');
  });

  /**
   * A service is `ok` and `healthy` as an entity whatever runs, so a service view passes the
   * readings of the deployment in each environment instead of that constant pair.
   */
  describe('the per-environment rollup', () => {
    it('names each environment, its version and what its deployment reports', () => {
      const el = render({
        name: 'orders',
        deployments: [
          row(),
          row({
            deployment: 'dep-staging',
            environment: { id: 'env-2', resourceId: 'env0000000002', name: 'staging' },
            version: 2,
            status: 'working',
            statusTone: 'working',
            health: 'unknown',
          }),
        ],
      });

      const rollup = el.querySelector('.deployment-rollup')!;
      expect(rollup.textContent).toContain('default');
      expect(rollup.textContent).toContain('v3');
      expect(rollup.textContent).toContain('staging');
      expect(rollup.textContent).toContain('v2');
      // coloured by the tone the backend classified, as everywhere else
      expect(rollup.querySelector('.status-text-stopped')?.textContent).toContain('idle');
      expect(rollup.querySelector('.status-text-provisioning')?.textContent).toContain('working');
    });

    /** "Status of what" has to be answerable, which is what the old service-level pair could not do. */
    it('links each row to the deployment the readings are of', () => {
      const el = render({ name: 'orders', deployments: [row()] });

      expect(el.querySelector('.deployment-rollup a')?.getAttribute('href')).toBe(
        '/deployments/dep-default',
      );
    });

    it('says a service runs nowhere rather than leaving the block out', () => {
      const el = render({ name: 'orders', deployments: [] });

      expect(el.textContent).toContain('Not deployed anywhere yet');
      expect(el.querySelector('.deployment-rollup')).toBeNull();
    });

    /**
     * A type that takes no readings reports `not_checked`, which the backend tells apart from the
     * `unknown` of a check that ran and could not tell. The panel only renders what it is sent.
     */
    it('renders the not-checked health a type without a check reports', () => {
      const el = render({ name: 'my-site', deployments: [row({ health: 'not_checked' })] });

      expect(el.textContent).toContain('not checked');
      expect(el.textContent).not.toContain('unknown');
    });

    /** The second line is the environments, so what the entity is joins the first one. */
    it('keeps created and updated on the first line', () => {
      const el = render({
        name: 'orders',
        created: '2026-08-09T10:00:00Z',
        updated: '2026-08-09T11:00:00Z',
        deployments: [row()],
      });

      const first = el.querySelector('.card-body > div')!;
      expect(first.textContent).toContain('Created');
      expect(first.textContent).toContain('Updated');
      // and the rollup stands under it, not between them
      expect(el.querySelector('.card-body > .deployment-rollup')).not.toBeNull();
    });

    it('leaves the block out for an entity whose own status is the answer', () => {
      const el = render({ name: 'web-1', status: 'idle', statusTone: 'ok', health: 'healthy' });

      expect(el.querySelector('.deployment-rollup')).toBeNull();
      expect(el.textContent).not.toContain('Deployed in');
    });
  });
});
