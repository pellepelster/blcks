import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { CopyButton } from './copy-button';

@Component({
  imports: [CopyButton],
  template: `
    <span #value>192.0.2.1</span>
    <blcks-copy-button [text]="'192.0.2.1'" [selectTarget]="value" label="the A record value" />
  `,
})
class Host {}

describe('CopyButton', () => {
  let fixture: ComponentFixture<Host>;
  let writeText: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
  });

  function button(): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector(
      '.copy-button',
    ) as HTMLButtonElement;
  }

  it('copies the text to the clipboard and shows a confirmation', async () => {
    expect(button().textContent).toContain('Copy');
    expect(button().getAttribute('aria-label')).toBe('Copy the A record value');

    button().click();

    expect(writeText).toHaveBeenCalledWith('192.0.2.1');

    await Promise.resolve();
    fixture.detectChanges();
    expect(button().textContent).toContain('Copied');
  });

  it('offers to select the target when the clipboard api is unavailable', () => {
    Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true });

    const rerendered = TestBed.createComponent(Host);
    rerendered.detectChanges();
    const rerenderedButton = (rerendered.nativeElement as HTMLElement).querySelector(
      '.copy-button',
    ) as HTMLButtonElement;

    expect(rerenderedButton.textContent).toContain('Select');
    expect(rerenderedButton.getAttribute('aria-label')).toBe('Select the A record value');

    rerenderedButton.click();

    expect(window.getSelection()?.toString()).toContain('192.0.2.1');
    expect(writeText).not.toHaveBeenCalled();
  });

  it('selects the target when the clipboard refuses', async () => {
    writeText.mockRejectedValue(new DOMException('Write permission denied.', 'NotAllowedError'));
    window.getSelection()?.removeAllRanges();

    button().click();
    await Promise.resolve();
    await Promise.resolve();
    fixture.detectChanges();

    expect(window.getSelection()?.toString()).toContain('192.0.2.1');
    expect(button().textContent).not.toContain('Copied');
  });
});
