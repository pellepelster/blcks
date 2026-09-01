import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { forkJoin } from 'rxjs';

import {
  JavaSpringControllerService,
  JavaSpringResponse,
  ServicesControllerService,
  ServiceStatusResponse,
  ServiceVersionResponse,
} from '../api';
import { loaded } from '../shared';

/** What the view and its tabs read: the service, its status and its stored versions. */
export interface LoadedJavaSpring {
  service: JavaSpringResponse | null;
  status: ServiceStatusResponse | null;
  versions: ServiceVersionResponse[];
}

/**
 * The service behind `/services/java-spring/:id`, read once for the view shell and every tab
 * under it, so a tab renders what the view already holds instead of asking for the same service
 * again on every tab click.
 */
@Injectable()
export class JavaSpringStore {
  private readonly javaSpringService = inject(JavaSpringControllerService);
  private readonly serviceService = inject(ServicesControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly view = loaded<LoadedJavaSpring>(
    forkJoin({
      service: this.javaSpringService.getJavaSpringService(this.id),
      status: this.serviceService.getServiceStatus(this.id),
      versions: this.serviceService.getServiceVersions(this.id),
    }),
    { service: null, status: null, versions: [] },
  );
}
