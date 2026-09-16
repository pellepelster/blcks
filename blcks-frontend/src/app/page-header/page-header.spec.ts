import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { HELP_OPEN_STORAGE_KEY, HelpContext } from '../help/help-context';
import { type HelpText } from '../i18n';
import { PageHeader } from './page-header';

@Component({
  imports: [PageHeader],
  template: `
    @if (shown()) {
      <blcks-page-header title="orders" [help]="help()" />
    }
  `,
})
class Host {
  readonly shown = signal(true);
  readonly help = signal<HelpText | null>(null);
}

describe('PageHeader', () => {
  let fixture: ComponentFixture<Host>;
  let context: HelpContext;

  beforeEach(async () => {
    localStorage.removeItem(HELP_OPEN_STORAGE_KEY);
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    context = TestBed.inject(HelpContext);
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  function toggle(): HTMLButtonElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector('[data-help-toggle]');
  }

  it('draws no toggle and declares nothing without help', () => {
    expect(toggle()).toBeNull();
    expect(context.view()).toBeNull();
  });

  it('declares its help and opens the drawer from the toggle', () => {
    const help: HelpText = { summary: 'a thing' };
    fixture.componentRef.instance.help.set(help);
    fixture.detectChanges();

    expect(context.view()).toBe(help);
    expect(toggle()!.getAttribute('aria-expanded')).toBe('false');

    toggle()!.click();
    fixture.detectChanges();
    expect(context.open()).toBe(true);
    expect(toggle()!.getAttribute('aria-expanded')).toBe('true');
  });

  it('clears what it declared when it leaves, and nothing else', () => {
    const help: HelpText = { summary: 'a thing' };
    fixture.componentRef.instance.help.set(help);
    fixture.detectChanges();

    // a header that follows declared before this one was destroyed
    const next: HelpText = { summary: 'the next thing' };
    context.view.set(next);
    fixture.componentRef.instance.shown.set(false);
    fixture.detectChanges();
    expect(context.view()).toBe(next);

    context.view.set(help);
    fixture.componentRef.instance.shown.set(true);
    fixture.detectChanges();
    fixture.componentRef.instance.shown.set(false);
    fixture.detectChanges();
    expect(context.view()).toBeNull();
  });
});
