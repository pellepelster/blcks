import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { HELP_OPEN_STORAGE_KEY, HelpContext } from './help-context';
import { HelpDrawer } from './help-drawer';

@Component({
  imports: [HelpDrawer],
  template: `
    <button type="button" id="opener">open</button>
    <input id="field" />
    <blcks-help-drawer />
  `,
})
class Host {}

describe('HelpDrawer', () => {
  let fixture: ComponentFixture<Host>;
  let context: HelpContext;

  beforeEach(async () => {
    localStorage.removeItem(HELP_OPEN_STORAGE_KEY);
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    context = TestBed.inject(HelpContext);
    fixture = TestBed.createComponent(Host);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  });

  afterEach(() => fixture.nativeElement.remove());

  function el(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function drawer(): HTMLElement | null {
    return el().querySelector('[data-help-drawer]');
  }

  function press(key: string, target: Element = document.body): void {
    target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    fixture.detectChanges();
  }

  it('renders nothing while closed', () => {
    expect(drawer()).toBeNull();
  });

  it('shows the view, the tab section and the terms once open', () => {
    context.view.set({ summary: 'What a thing is.', body: ['More.'], terms: ['service'] });
    context.tab.set({
      label: 'Logs',
      help: { summary: 'The lines.', terms: ['server', 'service'] },
    });
    context.show();
    fixture.detectChanges();

    const text = drawer()!.textContent!;
    expect(text).toContain('What a thing is.');
    expect(text).toContain('More.');
    expect(text).toContain('Tab: Logs');
    expect(text).toContain('The lines.');
    // each term once, in the order named
    const terms = [...drawer()!.querySelectorAll('dt')].map((dt) => dt.textContent);
    expect(terms).toEqual(['Service', 'Server']);
  });

  it('says so when the page declared no help', () => {
    context.show();
    fixture.detectChanges();
    expect(drawer()!.textContent).toContain('This page has no help yet.');
  });

  it('takes the focus when it opens and hands it back when it closes', () => {
    const opener = el().querySelector<HTMLButtonElement>('#opener')!;
    opener.focus();
    context.show();
    fixture.detectChanges();
    expect(document.activeElement).toBe(drawer());

    press('Escape');
    expect(drawer()).toBeNull();
    expect(document.activeElement).toBe(opener);
  });

  it('toggles on ? from the page but not from a field', () => {
    press('?');
    expect(drawer()).toBeNull(); // nothing declared, nothing to open

    context.view.set({ summary: 'a thing' });
    press('?');
    expect(drawer()).not.toBeNull();

    press('?', el().querySelector('#field')!);
    expect(drawer()).not.toBeNull();

    press('?');
    expect(drawer()).toBeNull();
  });

  it('leaves Escape to an open dialog', () => {
    context.show();
    fixture.detectChanges();
    const dialog = document.createElement('div');
    dialog.setAttribute('role', 'dialog');
    document.body.appendChild(dialog);
    try {
      press('Escape');
      expect(drawer()).not.toBeNull();
    } finally {
      dialog.remove();
    }
  });
});
