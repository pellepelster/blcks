import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { HealthCell, StatusCell } from './status-cells';
import { EntityStatusTone } from './status-tone';

@Component({
  imports: [StatusCell, HealthCell],
  template: `
    <table>
      <tbody>
        <tr>
          <td blcksStatusCell [status]="status" [tone]="tone"></td>
          <td blcksHealthCell [health]="health"></td>
        </tr>
      </tbody>
    </table>
  `,
})
class Host {
  status = 'idle';
  tone: EntityStatusTone = 'ok';
  health = 'healthy';
}

describe('StatusCell / HealthCell', () => {
  function render(inputs: Partial<Host> = {}): HTMLElement {
    const fixture = TestBed.createComponent(Host);
    Object.assign(fixture.componentInstance, inputs);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders both values as colored cells that stay direct children of the row', () => {
    const el = render();
    const cells = el.querySelectorAll('tr > td');

    expect(cells).toHaveLength(2);
    // a status with nothing to do is quiet; only the health beside it is green
    expect(cells[0].classList.contains('status-text-stopped')).toBe(true);
    expect(cells[0].textContent).toContain('idle');
    expect(cells[1].classList.contains('status-text-running')).toBe(true);
    expect(cells[1].textContent).toContain('healthy');
  });

  it('colors the status by its tone, not by the value it labels', () => {
    const el = render({ status: 'missing', tone: 'error' });
    const status = el.querySelectorAll('td')[0];

    expect(status.classList.contains('status-text-failed')).toBe(true);
    expect(status.textContent).toContain('missing');
  });

  it('falls back to the stopped color for an unmapped tone or health', () => {
    const el = render({ tone: 'unexpected' as EntityStatusTone, health: 'unexpected' });
    const cells = el.querySelectorAll('td');

    expect(cells[0].classList.contains('status-text-stopped')).toBe(true);
    expect(cells[1].classList.contains('status-text-stopped')).toBe(true);
  });
});
