import { catchError, forkJoin, map, Observable, of } from 'rxjs';

import { ServiceFrontendConfiguration, ServicesControllerService } from '../api';

/**
 * What the generic {@link ServiceEditor}/{@link ServiceView} need from a loaded
 * service, regardless of which endpoint serves it: the promoted name/type plus
 * the flat configuration attributes the form is populated from. Type-specific
 * responses (e.g. `PageResponse`) are structural supersets.
 */
export interface EditableService {
  name: string;
  type: string;
  [attribute: string]: unknown;
}

/** Loads the service to edit/view; defaults to the generic /services endpoint. */
export type ServiceLoader = (id: string) => Observable<EditableService>;

/** Persists the edited configuration; defaults to the generic /services endpoint. */
export type ServiceSaver = (
  id: string,
  configuration: Record<string, unknown>,
) => Observable<unknown>;

/** A loaded service together with the frontend configuration describing its type. */
export interface ResolvedService {
  service: EditableService;
  config: ServiceFrontendConfiguration;
}

/**
 * What {@link resolveService} answers: the service and its configuration, or one of the two
 * reasons there is none to show. They are told apart because they ask different things of the
 * reader - a service that is not there is nothing to wait for, a request that failed is.
 */
export type ServiceResolution =
  | {
      readonly kind: 'found';
      readonly service: EditableService;
      readonly config: ServiceFrontendConfiguration;
    }
  | { readonly kind: 'not-found' }
  | { readonly kind: 'error' };

/**
 * Loads a service and the frontend configurations in parallel and picks the
 * configuration describing the service's type, guarding [expectedType] so a view
 * scoped to one type does not render another.
 *
 * `not-found` covers no configuration describing the type and a type that is not the expected
 * one - a 404 from the loader is a request that failed, and reads as `error` like any other:
 * the console cannot tell a service that was deleted from an api that is down.
 */
export function resolveService(
  loader: ServiceLoader,
  id: string,
  services: ServicesControllerService,
  expectedType?: string,
): Observable<ServiceResolution> {
  return forkJoin({
    service: loader(id),
    configs: services.uiConfigurations(),
  }).pipe(
    map(({ service, configs }): ServiceResolution => {
      const config = configs.find((candidate) => candidate.type === service.type);
      if (!config || (expectedType !== undefined && service.type !== expectedType)) {
        return { kind: 'not-found' };
      }
      return { kind: 'found', service, config };
    }),
    catchError(() => of<ServiceResolution>({ kind: 'error' })),
  );
}
