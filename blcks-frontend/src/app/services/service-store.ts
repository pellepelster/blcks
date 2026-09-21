import { computed, inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { forkJoin, map } from 'rxjs';

import { ServicesControllerService, ServiceStatusResponse, ServiceVersionResponse } from '../api';
import { polled, WHOLE_LIST_PAGE_SIZE } from '../shared';
import { SERVICE_TYPE_VIEW, ServiceTypeView, ViewableService } from './service-type-view';
import { newestVersion, sortedVersions } from './service-versions';

/** What the view and its tabs read: the service, its status and its stored versions. */
export interface LoadedService<T extends ViewableService = ViewableService> {
  service: T | null;
  status: ServiceStatusResponse | null;
  versions: ServiceVersionResponse[];
}

/**
 * The service behind `/services/<type>/:id`, read once for the view shell and every tab under it,
 * so a tab renders what the view holds rather than asking again. Provided by the shell; the type's
 * endpoint comes from the {@link ServiceTypeView} its route provides.
 *
 * The three requests share one state: a tab that rendered the service while the status call failed
 * would show a missing summary rather than a service that could not be read.
 *
 * Polled, because the status of each environment is written by the reconcile loop: a service
 * deployed from this very page would say `pending` until the page is reloaded (see
 * {@link STATUS_POLL_MS}).
 */
@Injectable()
export class ServiceStore<T extends ViewableService = ViewableService> {
  private readonly serviceService = inject(ServicesControllerService);

  readonly typeView = inject(SERVICE_TYPE_VIEW) as ServiceTypeView<T>;

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The type, known from the route before the service is - a tab gated on it renders at once. */
  readonly type = this.typeView.type;

  readonly view = polled<LoadedService<T>>(
    () =>
      forkJoin({
        service: this.typeView.load(this.id),
        status: this.serviceService.getServiceStatus(this.id),
        // The newest versions: the shell walks previous/next through them and names the current
        // one. The console has no version list to page, so it reads the largest page rather than a
        // window of one.
        versions: this.serviceService
          .listServiceVersions(this.id, 0, WHOLE_LIST_PAGE_SIZE)
          .pipe(map((page) => page.items)),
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
