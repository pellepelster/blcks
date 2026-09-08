import { Signal } from '@angular/core';

/**
 * A DI context exposing the configuration json the surrounding dynamic form assembled so far. A
 * custom control receives it through {@link CustomControlHost} as its `model` input, to fetch its
 * choices from the backend for the current state.
 *
 * The form host provides it with `{ provide: DynamicFormModel, useExisting: <component> }`.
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
