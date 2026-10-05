import { InjectionToken, Provider, Type } from '@angular/core';
import { map, Observable } from 'rxjs';

import { DropdownChoice } from '../../api/model/dropdown-choice';

export interface EntitySource {
  choices(): Observable<DropdownChoice[]>;
}

export function entityChoices<T extends { id: string; name: string }>(
  entities: Observable<T[]>,
): Observable<DropdownChoice[]> {
  return entities.pipe(map((all) => all.map(({ id, name }) => ({ label: name, name: id }))));
}

export interface EntitySourceRegistration {
  entity: string;
  source: Type<EntitySource>;
}

export const ENTITY_SOURCE = new InjectionToken<EntitySourceRegistration[]>('ENTITY_SOURCE');

export function provideEntitySource(entity: string, source: Type<EntitySource>): Provider {
  return { provide: ENTITY_SOURCE, multi: true, useValue: { entity, source } };
}
