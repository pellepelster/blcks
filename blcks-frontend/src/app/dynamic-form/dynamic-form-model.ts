import { Signal } from '@angular/core';

export abstract class DynamicFormModel {
  abstract readonly model: Signal<Record<string, unknown>>;
  abstract readonly serviceType: Signal<string>;
  abstract readonly serviceId: Signal<string | undefined>;
}
