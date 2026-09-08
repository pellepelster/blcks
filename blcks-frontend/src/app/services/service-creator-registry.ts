import { Injectable, Injector, inject } from '@angular/core';

import { SERVICE_CREATOR, ServiceCreator } from './service-creator';

/**
 * Resolves the {@link ServiceCreator} registered (via {@link provideServiceCreator})
 * for a service type. Collected once from the root injector's multi-provider; the
 * creator instance itself is created through DI so it can inject the API services.
 */
@Injectable({ providedIn: 'root' })
export class ServiceCreatorRegistry {
  private readonly injector = inject(Injector);
  private readonly byType = new Map(
    (inject(SERVICE_CREATOR, { optional: true }) ?? []).map(
      (registration) => [registration.type, registration.creator] as const,
    ),
  );

  resolve(type: string): ServiceCreator | undefined {
    const creator = this.byType.get(type);
    return creator ? this.injector.get(creator) : undefined;
  }
}
