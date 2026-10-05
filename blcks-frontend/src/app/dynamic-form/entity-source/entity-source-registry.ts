import { Injectable, Injector, inject } from '@angular/core';

import { ENTITY_SOURCE, EntitySource } from './entity-source';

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
