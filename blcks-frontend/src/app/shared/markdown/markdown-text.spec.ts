import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { MarkdownText } from './markdown-text';

@Component({
  imports: [MarkdownText],
  template: `<blcks-markdown-text [paragraphs]="paragraphs()" />`,
})
class Host {
  readonly paragraphs = signal<string[]>(['A **bold** word.', '- one\n- two']);
}

describe('MarkdownText', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));

  it('shows the plain paragraphs at once', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();

    const paragraphs = (fixture.nativeElement as HTMLElement).querySelectorAll('.markdown-body p');
    expect(paragraphs.length).toBe(2);
  });

  it('renders the paragraphs as one markdown text', async () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.markdown-body strong')?.textContent).toBe('bold');
    expect(element.querySelectorAll('.markdown-body li').length).toBe(2);
  });

  it('renders again when the text changes', async () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await fixture.whenStable();

    fixture.componentInstance.paragraphs.set(['`code`']);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.markdown-body code')?.textContent,
    ).toBe('code');
  });
});
