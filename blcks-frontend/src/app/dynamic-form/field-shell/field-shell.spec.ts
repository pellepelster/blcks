import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { type HelpText } from '../../i18n';
import { FieldShell } from './field-shell';

@Component({
  imports: [FieldShell],
  template: `
    <blcks-field-shell for="name" label="Name" [description]="description()" [help]="help()">
      <input id="name" class="form-control" />
    </blcks-field-shell>
  `,
})
class Host {
  readonly description = signal('');
  readonly help = signal<HelpText | null>(null);
}

describe('FieldShell', () => {
  let fixture: ComponentFixture<Host>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  function el(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the label pointing at the control, and no toggle without help', () => {
    expect(el().querySelector('label')?.getAttribute('for')).toBe('name');
    expect(el().querySelector('[data-field-help-toggle]')).toBeNull();
    expect(el().querySelector('[data-field-help]')).toBeNull();
  });

  it('gives the description the id a control names', () => {
    fixture.componentRef.instance.description.set('One line.');
    fixture.detectChanges();
    expect(el().querySelector('#name-description')?.textContent).toContain('One line.');
  });

  it('opens the explanation from its toggle and closes it again', () => {
    fixture.componentRef.instance.help.set({ summary: 'Why it exists.', body: ['And more.'] });
    fixture.detectChanges();

    const toggle = el().querySelector<HTMLButtonElement>('[data-field-help-toggle]')!;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect(toggle.getAttribute('aria-controls')).toBe('name-help');
    expect(toggle.getAttribute('aria-label')).toBe('Explain Name');
    expect(el().querySelector('[data-field-help]')).toBeNull();

    toggle.click();
    fixture.detectChanges();
    const help = el().querySelector('#name-help')!;
    expect(help.textContent).toContain('Why it exists.');
    expect(help.textContent).toContain('And more.');
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(toggle.getAttribute('aria-label')).toBe('Hide the explanation of Name');

    toggle.click();
    fixture.detectChanges();
    expect(el().querySelector('[data-field-help]')).toBeNull();
  });
});
