import { Component, ElementRef, HostListener, computed, inject, signal } from '@angular/core';

import { Translations } from '../../i18n';
import { MenuKeyboard } from '../../shared/menu-keyboard';
import { FieldShell } from '../field-shell/field-shell';
import { MultiChoiceControl } from '../multi-choice-control';

/**
 * Multi-select control rendered as removable tags plus a dropdown of checkable
 * choices. Its value is the list of selected choice `name`s, kept in the
 * choices' declared order; tags and checkboxes show the choice `label`. Used for
 * a choice option whose `display` is `tag`.
 */
@Component({
  imports: [FieldShell, MenuKeyboard],
  selector: 'blcks-tag-select',
  templateUrl: './tag-select.html',
  styleUrl: './tag-select.css',
})
export class TagSelect extends MultiChoiceControl {
  protected readonly t = inject(Translations).messages;

  private readonly host = inject(ElementRef<HTMLElement>);

  protected readonly open = signal(false);

  /** Selected choices in declared order, for rendering the tags. */
  protected readonly selectedChoices = computed(() =>
    this.choices().filter((choice) => this.selected().includes(choice.name)),
  );

  protected toggleOpen(): void {
    if (!this.disabled()) {
      this.open.update((open) => !open);
    }
  }

  protected toggle(name: string): void {
    if (this.disabled()) {
      return;
    }
    const picked = new Set(this.selected());
    if (picked.has(name)) {
      picked.delete(name);
    } else {
      picked.add(name);
    }
    this.setSelected(picked);
    this.onTouched();
  }

  protected remove(name: string): void {
    this.toggle(name);
  }

  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: MouseEvent): void {
    if (this.open() && !this.host.nativeElement.contains(event.target as Node)) {
      this.open.set(false);
      // closing by clicking away counts as leaving the control
      this.onTouched();
    }
  }
}
