import { Injectable, Injector, inject } from '@angular/core';

import { SERVICE_CREATOR, ServiceCreator } from './service-creator';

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
