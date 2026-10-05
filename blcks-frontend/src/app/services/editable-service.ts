import { catchError, forkJoin, map, Observable, of } from 'rxjs';

import { ServiceFrontendConfiguration, ServicesControllerService } from '../api';

export interface EditableService {
  name: string;
  type: string;
  [attribute: string]: unknown;
}

export type ServiceLoader = (id: string) => Observable<EditableService>;

export type ServiceSaver = (
  id: string,
  configuration: Record<string, unknown>,
) => Observable<unknown>;

export interface ResolvedService {
  service: EditableService;
  config: ServiceFrontendConfiguration;
}

export type ServiceResolution =
  | {
      readonly kind: 'found';
      readonly service: EditableService;
      readonly config: ServiceFrontendConfiguration;
    }
  | { readonly kind: 'not-found' }
  | { readonly kind: 'error' };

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
