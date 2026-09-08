import { InjectionToken, Provider, Type } from '@angular/core';
import { map, Observable } from 'rxjs';

import { DropdownChoice } from '../../api/model/dropdown-choice';

/**
 * Supplies the pickable entities for an `entitylist` option: `name` is the
 * entity id written to the configuration, `label` its display text. Implemented
 * as an injectable class so a source can use the API services.
 */
export interface EntitySource {
  choices(): Observable<DropdownChoice[]>;
}

/**
 * The choices an entity kind offers: its id is what the configuration stores, its name is
 * what the reader picks by. Every source answers this way, so none spells it out again.
 */
export function entityChoices<T extends { id: string; name: string }>(
  entities: Observable<T[]>,
): Observable<DropdownChoice[]> {
  return entities.pipe(map((all) => all.map(({ id, name }) => ({ label: name, name: id }))));
}

/** Maps a backend `entitylist` option's `entity` key to the source supplying its choices. */
export interface EntitySourceRegistration {
  entity: string;
  source: Type<EntitySource>;
}

/** Multi-provider token collecting every registered entity source. */
export const ENTITY_SOURCE = new InjectionToken<EntitySourceRegistration[]>('ENTITY_SOURCE');

/**
 * Registers [source] as the supplier of pickable entities for
 * `EntityListConfigurationOption`s whose `entity` is [entity]. Add the returned
 * provider to the application providers (it must be visible to the root
 * {@link EntitySourceRegistry}).
 */
export function provideEntitySource(entity: string, source: Type<EntitySource>): Provider {
  return { provide: ENTITY_SOURCE, multi: true, useValue: { entity, source } };
}
