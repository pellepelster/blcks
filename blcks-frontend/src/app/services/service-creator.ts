import { InjectionToken, Provider, Type } from '@angular/core';
import { Observable } from 'rxjs';

/**
 * Creates a service of one type through that type's own endpoint (e.g. `POST /pages`),
 * which is where the typed create request lives. The generic
 * {@link ServiceWizard} collects the inputs and hands them over: [name] comes from
 * the standard "General" step, [configuration] is the rest of the wizard's json.
 * Implemented as an injectable class so a creator can use the API services.
 */
export interface ServiceCreator {
  /** Answers the created service, whose id is where the wizard takes the reader next. */
  create(name: string, configuration: Record<string, unknown>): Observable<{ id: string }>;
}

/** Maps a service `type` to the creator posting it to that type's endpoint. */
export interface ServiceCreatorRegistration {
  type: string;
  creator: Type<ServiceCreator>;
}

/** Multi-provider token collecting every registered service creator. */
export const SERVICE_CREATOR = new InjectionToken<ServiceCreatorRegistration[]>('SERVICE_CREATOR');

/**
 * Registers [creator] as the way services of [type] are created. Add the returned
 * provider to the application providers (it must be visible to the root
 * {@link ServiceCreatorRegistry}); a type without one is not offered in the wizard's
 * type chooser, since there would be no endpoint to submit it to.
 */
export function provideServiceCreator(type: string, creator: Type<ServiceCreator>): Provider {
  return { provide: SERVICE_CREATOR, multi: true, useValue: { type, creator } };
}
