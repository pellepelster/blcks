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

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), ' +
  'textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

let nextId = 0;

@Component({
  selector: 'blcks-modal',
  templateUrl: './modal.html',
  host: { '(document:keydown.escape)': 'onEscape()' },
})
export class Modal {
  protected readonly t = inject(Translations).messages;

  readonly title = input.required<string>();
  readonly dismissible = input(true);
  readonly size = input<'lg' | 'xl' | null>(null);
  readonly closed = output<void>();

  protected readonly titleId = `blcks-modal-title-${nextId++}`;

  private readonly dialog = viewChild.required<ElementRef<HTMLElement>>('dialog');

  constructor() {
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

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Tab') {
      this.trap(event);
    }
  }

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
