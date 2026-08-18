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
 * Loads a service and the frontend configurations in parallel and picks the
 * configuration describing the service's type, guarding [expectedType] so a view
 * scoped to one type does not render another.
 *
 * Emits `null` for every "not found" case the editor and the read-only view both
 * render the same way - the request failed, no configuration describes the type, or
 * the type is not the expected one - so callers need a single branch instead of a
 * duplicated error handler.
 */
export function resolveService(
  loader: ServiceLoader,
  id: string,
  services: ServicesControllerService,
  expectedType?: string,
): Observable<ResolvedService | null> {
  return forkJoin({
    service: loader(id),
    configs: services.uiConfigurations(),
  }).pipe(
    map(({ service, configs }) => {
      const config = configs.find((candidate) => candidate.type === service.type);
      if (!config || (expectedType !== undefined && service.type !== expectedType)) {
        return null;
      }
      return { service, config };
    }),
    catchError(() => of(null)),
  );
}
