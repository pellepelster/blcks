import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';

import { SecretValue } from './secret-value';

@Component({
  imports: [SecretValue],
  template: `<blcks-secret-value [value]="'s3cret'" [label]="'the password'" />`,
})
class Host {}

describe('SecretValue', () => {
  async function render() {
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture;
  }

  it('hides the secret until the reader asks for it', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.textContent).not.toContain('s3cret');
    const show = el.querySelector('.secret-value__button') as HTMLButtonElement;
    expect(show.getAttribute('aria-label')).toBe('Show the password');

    show.click();
    fixture.detectChanges();

    expect(el.textContent).toContain('s3cret');
    expect(show.getAttribute('aria-label')).toBe('Hide the password');

    show.click();
    fixture.detectChanges();

    expect(el.textContent).not.toContain('s3cret');
  });

  it('masks every secret the same way', async () => {
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.textContent).toContain('••••••••••••');
  });

  it('copies the secret while it is hidden', async () => {
    const written: string[] = [];
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText: (text: string) => (written.push(text), Promise.resolve()) },
    });
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.copy-button') as HTMLButtonElement).click();

    expect(written).toEqual(['s3cret']);
    expect(el.textContent).not.toContain('s3cret');
  });
});
