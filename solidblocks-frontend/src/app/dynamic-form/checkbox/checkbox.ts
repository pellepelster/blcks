import { Component, signal } from '@angular/core';

import { FieldControl } from '../field-control';

/**
 * Boolean form control rendered as a Bootstrap switch, with a label and any
 * backend validation errors matching its {@link field} name. The stored value
 * is a real boolean; an unset value reads as `false`.
 */
@Component({
  selector: 'app-checkbox',
  imports: [],
  templateUrl: './checkbox.html',
})
export class Checkbox extends FieldControl<boolean> {
  protected readonly value = signal(false);

  protected onToggle(event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    this.value.set(checked);
    this.onChange(checked);
  }

  override writeValue(value: boolean | null): void {
    this.value.set(value === true);
  }
}
