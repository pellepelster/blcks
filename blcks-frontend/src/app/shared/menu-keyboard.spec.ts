import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { MenuKeyboard } from './menu-keyboard';

@Component({
  imports: [MenuKeyboard],
  template: `
    <button type="button" id="toggle" (click)="open.set(!open())">toggle</button>
    <ul class="dropdown-menu" [class.show]="open()" blcksMenuKeyboard [open]="open()">
      @for (entry of entries(); track entry.label) {
        <li>
          <button type="button" class="dropdown-item" [disabled]="entry.disabled">
            {{ entry.label }}
          </button>
        </li>
      }
    </ul>
  `,
})
class Host {
  readonly open = signal(false);
  readonly entries = signal<{ label: string; disabled?: boolean }[]>([]);
}

describe('MenuKeyboard', () => {
  let fixture: ComponentFixture<Host>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    fixture = TestBed.createComponent(Host);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  });

  afterEach(() => fixture.nativeElement.remove());

  const focused = () => document.activeElement?.textContent?.trim();

  async function open(entries: { label: string; disabled?: boolean }[]): Promise<void> {
    fixture.componentInstance.entries.set(entries);
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
  }

  it('gives the first enabled entry the focus when the menu opens', async () => {
    await open([{ label: 'staging', disabled: true }, { label: 'prod' }, { label: 'dev' }]);

    expect(focused()).toBe('prod');
  });

  // the menus of the action bar read their entries on opening and show a loading line until
  // they arrive, so the focus has to follow the entries rather than the opening
  it('gives the focus to entries that arrive after the menu opened', async () => {
    await open([]);
    expect(focused()).not.toBe('prod');

    fixture.componentInstance.entries.set([{ label: 'prod' }, { label: 'dev' }]);
    fixture.detectChanges();
    await fixture.whenStable();
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(focused()).toBe('prod');
  });

  it('walks the enabled entries with the arrow keys, Home and End', async () => {
    await open([{ label: 'dev' }, { label: 'staging', disabled: true }, { label: 'prod' }]);
    const menu = fixture.nativeElement.querySelector('.dropdown-menu') as HTMLElement;
    const press = (key: string) =>
      menu.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));

    press('ArrowDown');
    expect(focused()).toBe('prod');
    press('ArrowDown');
    expect(focused()).toBe('dev');
    press('ArrowUp');
    expect(focused()).toBe('prod');
    press('Home');
    expect(focused()).toBe('dev');
    press('End');
    expect(focused()).toBe('prod');
  });
});
