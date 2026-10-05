import { Component } from '@angular/core';

import { FieldShell } from '../field-shell/field-shell';
import { MultiChoiceControl } from '../multi-choice-control';

@Component({
  imports: [FieldShell],
  selector: 'blcks-multi-select',
  templateUrl: './multi-select.html',
})
export class MultiSelect extends MultiChoiceControl {
  protected toggle(name: string, checked: boolean): void {
    const picked = new Set(this.selected());
    if (checked) {
      picked.add(name);
    } else {
      picked.delete(name);
    }
    this.setSelected(picked);
  }
}
