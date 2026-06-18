import { inject } from '@angular/core';
import { ControlValueAccessor, NgControl } from '@angular/forms';

/**
 * Wires a {@link ControlValueAccessor} component to its {@link NgControl}
 * directly, instead of registering an `NG_VALUE_ACCESSOR` provider (which would
 * create a DI cycle when the same component also injects `NgControl`).
 *
 * Returns a getter that reports whether the bound control should surface a
 * client-side validation error — i.e. it is invalid and has been touched. Read
 * it from the template; zoneless change detection re-evaluates it on the input
 * and blur events that drive the control's value and touched state.
 */
export function bindControlValidity(accessor: ControlValueAccessor): () => boolean {
  const ngControl = inject(NgControl, { self: true, optional: true });
  if (ngControl) {
    ngControl.valueAccessor = accessor;
  }
  return () => {
    const control = ngControl?.control;
    return !!control && control.invalid && control.touched;
  };
}
