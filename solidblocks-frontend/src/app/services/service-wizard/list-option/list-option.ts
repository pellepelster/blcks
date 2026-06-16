import { Component, inject, input, signal } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import { ErrorMessageResponse, ListConfigurationOption } from '../../../api';
import { Input } from '../../../input/input';
import { buildListItemGroup } from '../wizard-form';

/**
 * Renders a list option as a stack of cards. Each card is one item (a group of
 * the option's sub-options); new items are added through a modal dialog and
 * removed via a per-card delete button.
 */
@Component({
  selector: 'app-list-option',
  imports: [ReactiveFormsModule, Input],
  templateUrl: './list-option.html',
  styleUrl: './list-option.css',
})
export class ListOption {
  private readonly fb = inject(FormBuilder);

  readonly option = input.required<ListConfigurationOption>();
  readonly array = input.required<FormArray>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly modalOpen = signal(false);
  protected readonly draft = signal<FormGroup | null>(null);

  protected itemGroups(): FormGroup[] {
    return this.array().controls as FormGroup[];
  }

  protected summary(item: FormGroup): string {
    return this.option()
      .options.map((sub) => `${sub.name}: ${item.get(sub.id)?.value || '—'}`)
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
