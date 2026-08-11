import { Component } from '@angular/core';

import { ErrorMessageResponse } from '../api';
import { Input } from '../dynamic-form';

/**
 * Visual story page for the {@link Input} component, exercised by the Playwright
 * spec. Renders the input both without and with a backend validation error.
 */
@Component({
  selector: 'blcks-input-stories',
  imports: [Input],
  template: `
    <div class="container py-4" style="max-width: 32rem">
      <section data-story="default" class="mb-5">
        <h2 class="h5 mb-3">Without error</h2>
        <blcks-input label="Name" field="name" [errors]="[]" />
      </section>

      <section data-story="error">
        <h2 class="h5 mb-3">With error</h2>
        <blcks-input label="Name" field="name" [errors]="errors" />
      </section>
    </div>
  `,
})
export class InputStories {
  protected readonly errors: ErrorMessageResponse[] = [
    { code: 'INVALID_NAME', field: 'name', message: "name must be 'foo-bar'" },
  ];
}
