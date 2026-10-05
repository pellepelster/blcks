import { DestroyRef, Directive, effect, ElementRef, inject, input } from '@angular/core';

@Directive({
  selector: '[blcksMenuKeyboard]',
  host: { '(keydown)': 'onKeydown($event)' },
})
export class MenuKeyboard {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly open = input.required<boolean>();
  readonly items = input('.dropdown-item');

  private observer: MutationObserver | null = null;

  constructor() {
    effect(() => {
      this.observer?.disconnect();
      this.observer = null;
      if (!this.open()) {
        return;
      }
      queueMicrotask(() => this.focusFirst());
      this.observer = new MutationObserver(() => this.focusFirst());
      this.observer.observe(this.host.nativeElement, { childList: true, subtree: true });
    });
    inject(DestroyRef).onDestroy(() => this.observer?.disconnect());
  }

  private focusFirst(): void {
    const entries = this.entries();
    if (entries.length === 0 || this.host.nativeElement.contains(document.activeElement)) {
      return;
    }
    entries[0].focus();
  }

  protected onKeydown(event: KeyboardEvent): void {
    const entries = this.entries();
    if (entries.length === 0) {
      return;
    }
    const current = entries.indexOf(document.activeElement as HTMLElement);
    let next: number | null = null;
    switch (event.key) {
      case 'ArrowDown':
        next = current < 0 ? 0 : (current + 1) % entries.length;
        break;
      case 'ArrowUp':
        next = current <= 0 ? entries.length - 1 : current - 1;
        break;
      case 'Home':
        next = 0;
        break;
      case 'End':
        next = entries.length - 1;
        break;
    }
    if (next !== null) {
      event.preventDefault();
      entries[next].focus();
    }
  }

  private entries(): HTMLElement[] {
    return Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>(this.items())).filter(
      (entry) => !(entry as HTMLButtonElement).disabled,
    );
  }
}
