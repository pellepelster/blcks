import { Injectable, Type, inject } from '@angular/core';

import { CUSTOM_CONFIG_CONTROL } from './custom-control';

@Injectable({ providedIn: 'root' })
export class CustomControlRegistry {
  private readonly byType = new Map<string, Type<unknown>>(
    (inject(CUSTOM_CONFIG_CONTROL, { optional: true }) ?? []).map(
      (registration) => [registration.type, registration.component] as const,
    ),
  );

  resolve(type: string): Type<unknown> | undefined {
    return this.byType.get(type);
  }
}
