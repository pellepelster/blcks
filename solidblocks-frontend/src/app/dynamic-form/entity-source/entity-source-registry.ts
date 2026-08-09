import { Injectable, Injector, inject } from '@angular/core';

import { ENTITY_SOURCE, EntitySource } from './entity-source';

/**
 * Resolves the {@link EntitySource} registered (via {@link provideEntitySource})
 * for an `entitylist` option's `entity` key. Collected once from the root
 * injector's multi-provider; the source instance itself is created through DI so
 * it can inject the API services.
 */
@Injectable({ providedIn: 'root' })
export class EntitySourceRegistry {
  private readonly injector = inject(Injector);
  private readonly byEntity = new Map(
    (inject(ENTITY_SOURCE, { optional: true }) ?? []).map(
      (registration) => [registration.entity, registration.source] as const,
    ),
  );

  resolve(entity: string): EntitySource | undefined {
    const source = this.byEntity.get(entity);
    return source ? this.injector.get(source) : undefined;
  }
}
