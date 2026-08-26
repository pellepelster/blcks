import { TestBed } from '@angular/core/testing';

import { EntityOverviewPanel } from './entity-overview-panel';

describe('EntityOverviewPanel', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EntityOverviewPanel],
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
      status: 'ok',
      statusTone: 'ok',
      health: 'healthy',
    });

    expect(el.textContent).toContain('example.com');
    expect(el.textContent).toContain('Created');
    expect(el.textContent).toContain('Updated');
    // Two running-toned values on the line: the status text is the first.
    const running = el.querySelectorAll('.status-text-running');
    expect(running[0].textContent).toContain('ok');
    expect(running[1].textContent).toContain('healthy');
    // name/status/health on the first line, created/updated on the second
    const lines = el.querySelectorAll('.card-body > div');
    expect(lines).toHaveLength(2);
    expect(lines[0].textContent).toContain('Status');
    expect(lines[1].textContent).toContain('Created');
  });

  it('colors the status by its tone, not by the value it labels', () => {
    const el = render({ name: 'example.com', status: 'missing', statusTone: 'error' });
    expect(el.querySelector('.status-text-failed')?.textContent).toContain('missing');
  });

  it('falls back to the stopped color when no tone was sent alongside the status', () => {
    const el = render({ name: 'example.com', status: 'ok' });
    expect(el.querySelector('.status-text-stopped')?.textContent).toContain('ok');
  });

  it('shows a dash for a never-updated entity', () => {
    const el = render({ name: 'example.com', created: '2026-08-09T10:00:00Z' });
    expect(el.textContent).toContain('-');
  });

  it('hides metadata and status/health while not loaded', () => {
    const el = render({ name: 'example.com' });
    expect(el.textContent).not.toContain('Created');
    expect(el.textContent).not.toContain('Status');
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
});
