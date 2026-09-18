import {
  afterNextRender,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

import { Translations } from '../../i18n';

/** What a tab stop inside the dialog is; the trap cycles between the first and the last of them. */
const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), ' +
  'textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

let nextId = 0;

/**
 * The one dialog of the console: a title, a body and a footer of buttons over a backdrop. Every
 * confirmation and add-item form renders through it, so they all close on Escape and on the close
 * button, take the focus when they open, hand it back when they close, and keep Tab inside.
 *
 * The host decides whether the dialog may close: [dismissible] is false while a request is on its
 * way, and the close button and Escape then do nothing. Closing is the host's too.
 *
 * - default - the body
 * - `[footer]` - the buttons, projected with `ngProjectAs="[footer]"`
 */
@Component({
  selector: 'blcks-modal',
  templateUrl: './modal.html',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class Modal {
  protected readonly t = inject(Translations).messages;

  readonly title = input.required<string>();
  readonly dismissible = input(true);
  /** Bootstrap's wider widths, `lg` (800px) or `xl` (1140px), for a dialog with a lot to read. */
  readonly size = input<'lg' | 'xl' | null>(null);
  readonly closed = output<void>();

  protected readonly titleId = `blcks-modal-title-${nextId++}`;

  private readonly dialog = viewChild.required<ElementRef<HTMLElement>>('dialog');

  constructor() {
    // The element the reader was on when the dialog opened, which is where they go back to;
    // read now, before the dialog takes the focus.
    const opener = document.activeElement as HTMLElement | null;
    afterNextRender(() => this.dialog().nativeElement.focus());
    inject(DestroyRef).onDestroy(() => opener?.focus?.());
  }

  protected onEscape(): void {
    if (this.dismissible()) {
      this.closed.emit();
    }
  }

  protected close(): void {
    if (this.dismissible()) {
      this.closed.emit();
    }
  }

  /** Only Tab is the dialog's business; every other key belongs to the control it landed on. */
  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Tab') {
      this.trap(event);
    }
  }

  /** Tab from the last tab stop goes to the first, and shift-tab from the first to the last. */
  private trap(event: KeyboardEvent): void {
    const stops = Array.from(this.dialog().nativeElement.querySelectorAll<HTMLElement>(FOCUSABLE));
    if (stops.length === 0) {
      return;
    }
    const first = stops[0];
    const last = stops[stops.length - 1];
    const active = document.activeElement;
    if (event.shiftKey && (active === first || active === this.dialog().nativeElement)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && active === last) {
      event.preventDefault();
      first.focus();
    }
  }
}
