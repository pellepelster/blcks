import { InjectionToken, Provider, Type } from '@angular/core';
import { Observable } from 'rxjs';

export interface ServiceCreator {
  create(name: string, configuration: Record<string, unknown>): Observable<{ id: string }>;
}

export interface ServiceCreatorRegistration {
  type: string;
  creator: Type<ServiceCreator>;
}

export const SERVICE_CREATOR = new InjectionToken<ServiceCreatorRegistration[]>('SERVICE_CREATOR');

export function provideServiceCreator(type: string, creator: Type<ServiceCreator>): Provider {
  return { provide: SERVICE_CREATOR, multi: true, useValue: { type, creator } };
}
