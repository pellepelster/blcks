import { Component, input } from '@angular/core';

/**
 * Label, optional description and validation feedback around a field control: the chrome every
 * {@link FieldControl} repeats. The control itself is projected:
 *
 * ```html
 * <blcks-field-shell [for]="id" [label]="label()" ... >
 *   <input [id]="id" class="form-control" ... />
 * </blcks-field-shell>
 * ```
 *
 * Bootstrap reveals `.invalid-feedback` beside a sibling `.form-control` alone, so a control that
 * is not one sets [blockFeedback].
 */
@Component({
  selector: 'blcks-field-shell',
  templateUrl: './field-shell.html',
})
export class FieldShell {
  /** Element id the label points at. */
  readonly for = input.required<string>();
  readonly label = input('');
  readonly description = input('');
  readonly required = input(false);
  /** Server-side messages for this field. */
  readonly fieldErrors = input<{ code: string; message: string }[]>([]);
  /** Client-side messages, shown only when there are no server-side ones. */
  readonly controlMessages = input<string[]>([]);
  readonly blockFeedback = input(false);
}
