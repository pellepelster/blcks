import { Component, computed, forwardRef, inject, input, signal } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import { ErrorMessageResponse, ListConfigurationOption } from '../../api';
import { Translations } from '../../i18n';
import { ConfigOption } from '../config-option/config-option';
import { buildListItemGroup, optionId, optionTitle } from '../wizard-form';

/**
 * Renders a list option as a stack of cards. Each card is one item (a group of
 * the option's sub-options); new items are added through a modal dialog and
 * removed via a per-card delete button.
 */
@Component({
  selector: 'blcks-list-option',
  // forwardRef: ConfigOption renders list options, so the two reference each other
  imports: [ReactiveFormsModule, forwardRef(() => ConfigOption)],
  templateUrl: './list-option.html',
})
export class ListOption {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly fb = inject(FormBuilder);

  readonly option = input.required<ListConfigurationOption>();
  readonly array = input.required<FormArray>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly modalOpen = signal(false);
  protected readonly draft = signal<FormGroup | null>(null);

  protected itemGroups(): FormGroup[] {
    return this.array().controls as FormGroup[];
  }

  protected readonly optionTitle = optionTitle;

  /** "Add <option title>" — the title is server-supplied, so it is filled in. */
  protected readonly addTitle = computed(() =>
    this.translations.format(this.t().dynamicForm.addItem, { title: optionTitle(this.option()) }),
  );

  protected summary(item: FormGroup): string {
    return this.option()
      .options.map((sub) => {
        const value = item.get(optionId(sub.attribute))?.value;
        // booleans render as true/false; a bare `value || '-'` would swallow `false`
        const rendered = typeof value === 'boolean' ? String(value) : value || '-';
        return `${sub.attribute}: ${rendered}`;
      })
      .join(', ');
  }

  protected openModal(): void {
    this.draft.set(buildListItemGroup(this.fb, this.option()));
    this.modalOpen.set(true);
  }

  protected closeModal(): void {
    this.modalOpen.set(false);
    this.draft.set(null);
  }

  protected add(): void {
    const draft = this.draft();
    if (!draft) {
      return;
    }
    this.array().push(draft);
    this.closeModal();
  }

  protected remove(index: number): void {
    this.array().removeAt(index);
  }
}
