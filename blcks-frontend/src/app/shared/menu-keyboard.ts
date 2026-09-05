import { DestroyRef, Directive, effect, ElementRef, inject, input } from '@angular/core';

/**
 * Keyboard access for a menu the console opens itself - the environment menus of the action
 * bar, the tag picker's list. Bootstrap's dropdown script is not loaded, so without this a menu
 * opens to the mouse only: the first entry takes the focus when the menu opens, the arrow keys
 * walk the entries, Home and End jump to the ends. Closing is the host's, on Escape and on a
 * click outside; a disabled entry is skipped, the way a reader would skip it.
 *
 * Put it on the element that holds the entries and tell it when the host opened it:
 * `<ul class="dropdown-menu" blcksMenuKeyboard [open]="menuOpen()">`.
 */
@Directive({
  selector: '[blcksMenuKeyboard]',
  host: { '(keydown)': 'onKeydown($event)' },
})
export class MenuKeyboard {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly open = input.required<boolean>();
  /** What an entry is; the buttons of a dropdown by default, the checkboxes of a tag list. */
  readonly items = input('.dropdown-item');

  /** Watches the entries while the menu is open; the menus of the action bar read theirs on opening. */
  private observer: MutationObserver | null = null;

  constructor() {
    effect(() => {
      this.observer?.disconnect();
      this.observer = null;
      if (!this.open()) {
        return;
      }
      // after the entries rendered, which they have not on the tick the signal flips - and
      // again when they arrive, for a menu that reads its entries on opening and shows a
      // "Loading…" line until they do
      queueMicrotask(() => this.focusFirst());
      this.observer = new MutationObserver(() => this.focusFirst());
      this.observer.observe(this.host.nativeElement, { childList: true, subtree: true });
    });
    inject(DestroyRef).onDestroy(() => this.observer?.disconnect());
  }

  /** The first entry takes the focus unless the reader already moved it into the menu. */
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
