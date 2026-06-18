import { Injectable, Type, inject } from '@angular/core';

import { CUSTOM_CONFIG_CONTROL } from './custom-control';

/**
 * Resolves the component registered (via {@link provideCustomControl}) for a
 * custom option `type`. Collected once from the root injector's multi-provider.
 */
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
