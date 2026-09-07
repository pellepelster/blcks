import { Component, input } from '@angular/core';

/**
 * One label/value pair projected into an {@link EntityOverviewPanel}. A view adds the facts only
 * its own entity has - the shape of a machine, the environment of a rollout - without the shared
 * panel growing an input for each of them.
 *
 * The host is the flex child the panel lays out, so it carries the block display and holds the
 * same two lines every field of the panel is built from.
 */
@Component({
  selector: 'blcks-overview-field',
  template: `
    <div class="label-mono">{{ label() }}</div>
    <div class="font-mono fw-semibold">{{ value() }}</div>
  `,
  styles: ':host { display: block; }',
})
export class OverviewField {
  readonly label = input.required<string>();
  readonly value = input.required<string | number>();
}
