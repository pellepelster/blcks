import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Modal } from './modal';

@Component({
  imports: [Modal],
  template: `
    <button type="button" id="opener" (click)="open.set(true)">open</button>
    @if (open()) {
      <blcks-modal title="Confirm" [dismissible]="dismissible()" (closed)="open.set(false)">
        <p>body</p>
        <ng-container ngProjectAs="[footer]">
          <button type="button" id="cancel">Cancel</button>
          <button type="button" id="ok">OK</button>
        </ng-container>
      </blcks-modal>
    }
  `,
})
class Host {
  readonly open = signal(false);
  readonly dismissible = signal(true);
}

describe('Modal', () => {
  let fixture: ComponentFixture<Host>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    fixture = TestBed.createComponent(Host);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  });

  afterEach(() => fixture.nativeElement.remove());

  function el(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function open(): void {
    el().querySelector<HTMLButtonElement>('#opener')!.focus();
    el().querySelector<HTMLButtonElement>('#opener')!.click();
    fixture.detectChanges();
  }

  it('names itself to assistive technology and takes the focus', async () => {
    open();
    await fixture.whenStable();

    const dialog = el().querySelector('[role="dialog"]')!;
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(document.getElementById(dialog.getAttribute('aria-labelledby')!)?.textContent).toBe(
      'Confirm',
    );
    expect(document.activeElement).toBe(dialog);
  });

  it('closes on Escape and on the close button, and hands the focus back', async () => {
    open();
    await fixture.whenStable();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(el().querySelector('.modal')).toBeNull();
    expect(document.activeElement?.id).toBe('opener');

    open();
    el().querySelector<HTMLButtonElement>('.btn-close')!.click();
    fixture.detectChanges();
    expect(el().querySelector('.modal')).toBeNull();
  });

  it('stays open while the host says it cannot be dismissed', () => {
    fixture.componentInstance.dismissible.set(false);
    open();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    el().querySelector<HTMLButtonElement>('.btn-close')!.click();
    fixture.detectChanges();

    expect(el().querySelector('.modal')).not.toBeNull();
    expect(el().querySelector<HTMLButtonElement>('.btn-close')!.disabled).toBe(true);
  });

  it('keeps Tab inside the dialog', () => {
    open();
    const ok = el().querySelector<HTMLButtonElement>('#ok')!;
    ok.focus();

    const tab = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
    el().querySelector('[role="dialog"]')!.dispatchEvent(tab);

    expect(tab.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(el().querySelector('.btn-close'));
  });
});
