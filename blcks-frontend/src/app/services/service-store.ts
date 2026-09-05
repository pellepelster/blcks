import { computed, inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { forkJoin } from 'rxjs';

import { ServicesControllerService, ServiceStatusResponse, ServiceVersionResponse } from '../api';
import { loaded } from '../shared';
import { SERVICE_TYPE_VIEW, ServiceTypeView, ViewableService } from './service-type-view';
import { newestVersion, sortedVersions } from './service-versions';

/** What the view and its tabs read: the service, its status and its stored versions. */
export interface LoadedService<T extends ViewableService = ViewableService> {
  service: T | null;
  status: ServiceStatusResponse | null;
  versions: ServiceVersionResponse[];
}

/**
 * The service behind `/services/<type>/:id`, read once for the view shell and every tab under
 * it, so a tab renders what the view already holds instead of asking for the same service again
 * on every tab click. Provided by the shell; the type's own endpoint comes from the
 * {@link ServiceTypeView} its route provides.
 *
 * The three requests share one state: a tab that rendered the service while the status call
 * failed would show a summary that is missing rather than a service that could not be read.
 */
@Injectable()
export class ServiceStore<T extends ViewableService = ViewableService> {
  private readonly serviceService = inject(ServicesControllerService);

  readonly typeView = inject(SERVICE_TYPE_VIEW) as ServiceTypeView<T>;

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The type, known from the route before the service is - a tab gated on it renders at once. */
  readonly type = this.typeView.type;

  readonly view = loaded<LoadedService<T>>(
    forkJoin({
      service: this.typeView.load(this.id),
      status: this.serviceService.getServiceStatus(this.id),
      versions: this.serviceService.getServiceVersions(this.id),
    }),
    { service: null, status: null, versions: [] },
  );

  readonly service = computed(() => this.view.value().service);
  readonly status = computed(() => this.view.value().status);

  /** The stored configuration versions, oldest first. */
  readonly versions = computed(() => sortedVersions(this.view.value().versions));

  /** The newest stored version - what the service currently is; null until the history is in. */
  readonly currentVersion = computed(() => newestVersion(this.view.value().versions));
}

/** The store of the enclosing service view, as the tab's own type sees it. */
export function injectServiceStore<T extends ViewableService>(): ServiceStore<T> {
  return inject(ServiceStore) as ServiceStore<T>;
}
