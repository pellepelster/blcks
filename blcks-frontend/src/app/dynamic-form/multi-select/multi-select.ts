import { Component } from '@angular/core';

import { FieldShell } from '../field-shell/field-shell';
import { MultiChoiceControl } from '../multi-choice-control';

/**
 * Multi-select control rendered as a checkbox list. Its value is the list of
 * selected choice `name`s, kept in the choices' declared order; each checkbox
 * shows the choice `label`. Used for a choice option whose `display` is `multi`.
 */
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
