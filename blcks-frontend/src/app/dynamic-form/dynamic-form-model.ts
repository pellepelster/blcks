import { Signal } from '@angular/core';

/**
 * DI context exposing the full configuration json assembled so far by the
 * surrounding dynamic form (the create wizard or the editor). Custom controls
 * receive it through {@link CustomControlHost} as their `model` input - e.g. to
 * fetch their choices from the backend based on the current state.
 *
 * The form host component provides it with
 * `{ provide: DynamicFormModel, useExisting: <component> }`.
 */
export abstract class DynamicFormModel {
  abstract readonly model: Signal<Record<string, unknown>>;
  /** The `type` of the service being configured (the consumer). */
  abstract readonly serviceType: Signal<string>;
  /**
   * Id of the service being edited, or undefined in the create wizard - where there is no
   * service yet. Controls that address the service itself (uploading a file to it) need it,
   * and render a hint instead of a dead control when it is absent.
   */
  abstract readonly serviceId: Signal<string | undefined>;
}
