import { Component, inject, input, signal } from '@angular/core';
import { FormArray, FormBuilder, FormGroup, ReactiveFormsModule } from '@angular/forms';

import {
  ChoiceConfigurationOption,
  DropdownChoice,
  ErrorMessageResponse,
  ListConfigurationOption,
  SimpleConfigurationOption,
} from '../../api';
import { CardSelect } from '../card-select/card-select';
import { Checkbox } from '../checkbox/checkbox';
import { Input } from '../input/input';
import { MultiSelect } from '../multi-select/multi-select';
import { Select } from '../select/select';
import { TagSelect } from '../tag-select/tag-select';
import {
  buildListItemGroup,
  CHOICE_DISPLAY,
  OPTION_TYPE,
  optionId,
  optionTitle,
} from '../wizard-form';

/**
 * Renders a list option as a stack of cards. Each card is one item (a group of
 * the option's sub-options); new items are added through a modal dialog and
 * removed via a per-card delete button.
 */
@Component({
  selector: 'app-list-option',
  imports: [ReactiveFormsModule, Input, Select, CardSelect, MultiSelect, TagSelect, Checkbox],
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

  protected readonly fieldId = optionId;
  protected readonly optionTitle = optionTitle;
  protected readonly optionType = OPTION_TYPE;
  protected readonly choiceDisplay = CHOICE_DISPLAY;

  protected choices(sub: SimpleConfigurationOption): DropdownChoice[] {
    return (sub as ChoiceConfigurationOption).choices;
  }

  protected display(sub: SimpleConfigurationOption): string {
    return (sub as ChoiceConfigurationOption).display;
  }

  protected summary(item: FormGroup): string {
    return this.option()
      .options.map((sub) => {
        const value = item.get(optionId(sub.attribute))?.value;
        // booleans render as true/false; a bare `value || '—'` would swallow `false`
        const rendered = typeof value === 'boolean' ? String(value) : value || '—';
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
