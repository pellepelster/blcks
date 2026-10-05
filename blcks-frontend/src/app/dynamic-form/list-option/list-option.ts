import { Component, computed, forwardRef, inject, input, signal } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import { ErrorMessageResponse, ListConfigurationOption } from '../../api';
import { Translations } from '../../i18n';
import { Modal } from '../../shared/modal/modal';
import { ConfigOption } from '../config-option/config-option';
import { buildListItemGroup, optionId, optionTitle } from '../wizard-form';
import { listItemSummary } from './list-summary';

@Component({
  selector: 'blcks-list-option',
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

  protected readonly nestedLists = computed(() => this.option().lists ?? []);

  protected readonly optionTitle = optionTitle;

  protected readonly addTitle = computed(() =>
    this.translations.format(this.t().dynamicForm.addItem, { title: optionTitle(this.option()) }),
  );

  protected summary(item: FormGroup): string {
    const option = this.option();
    const values = Object.fromEntries(
      option.options.map((sub) => [sub.attribute, item.get(optionId(sub.attribute))?.value]),
    );
    return listItemSummary(option, values);
  }

  protected atMaxItems(): boolean {
    const max = this.option().maxItems;
    return typeof max === 'number' && this.itemGroups().length >= max;
  }

  protected belowMinItems(): boolean {
    const min = this.option().minItems;
    return typeof min === 'number' && this.itemGroups().length < min;
  }

  protected atMaxItemsText(): string {
    return this.translations.format(this.t().dynamicForm.atMaxItems, {
      count: this.option().maxItems ?? 0,
    });
  }

  protected belowMinItemsText(): string {
    return this.translations.format(this.t().dynamicForm.belowMinItems, {
      count: this.option().minItems ?? 0,
    });
  }

  protected openModal(): void {
    if (this.atMaxItems()) {
      return;
    }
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
