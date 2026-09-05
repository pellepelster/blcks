import { Component, computed, forwardRef, inject, input, signal } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import { ErrorMessageResponse, ListConfigurationOption } from '../../api';
import { Translations } from '../../i18n';
import { Modal } from '../../shared/modal/modal';
import { ConfigOption } from '../config-option/config-option';
import { buildListItemGroup, optionId, optionTitle } from '../wizard-form';
import { listItemSummary } from './list-summary';

/**
 * Renders a list option as a stack of cards. Each card is one item (a group of
 * the option's sub-options); new items are added through a modal dialog and
 * removed via a per-card delete button.
 *
 * An item may carry lists of its own (`option.lists`), which render inside its card - a
 * database's users under the database. The dialog asks only for `option.options`, so adding
 * a database never opens a second dialog on top of the first: its users are added afterwards,
 * from the card.
 */
@Component({
  selector: 'blcks-list-option',
  // forwardRef: ConfigOption renders list options, so the two reference each other
  imports: [ReactiveFormsModule, Modal, forwardRef(() => ConfigOption)],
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

  /** The lists an item carries, rendered in its card; empty for a list of plain items. */
  protected readonly nestedLists = computed(() => this.option().lists ?? []);

  protected readonly optionTitle = optionTitle;

  /** "Add <option title>" - the title is server-supplied, so it is filled in. */
  protected readonly addTitle = computed(() =>
    this.translations.format(this.t().dynamicForm.addItem, { title: optionTitle(this.option()) }),
  );

  /** Built from the item's own fields only - a nested list is shown in the card, not the label. */
  protected summary(item: FormGroup): string {
    const option = this.option();
    const values = Object.fromEntries(
      option.options.map((sub) => [sub.attribute, item.get(optionId(sub.attribute))?.value]),
    );
    return listItemSummary(option, values);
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
    // Refused here, where each control can say what is missing. Pushed anyway, the card would
    // show only a summary and the form's Save would go grey without a word.
    if (draft.invalid) {
      draft.markAllAsTouched();
      return;
    }
    this.array().push(draft);
    this.closeModal();
  }

  protected remove(index: number): void {
    this.array().removeAt(index);
  }
}
