import { computed, inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { forkJoin, map } from 'rxjs';

import { ServicesControllerService, ServiceStatusResponse, ServiceVersionResponse } from '../api';
import { polled, WHOLE_LIST_PAGE_SIZE } from '../shared';
import { SERVICE_TYPE_VIEW, ServiceTypeView, ViewableService } from './service-type-view';
import { newestVersion, sortedVersions } from './service-versions';

export interface LoadedService<T extends ViewableService = ViewableService> {
  service: T | null;
  status: ServiceStatusResponse | null;
  versions: ServiceVersionResponse[];
}

@Injectable()
export class ServiceStore<T extends ViewableService = ViewableService> {
  private readonly serviceService = inject(ServicesControllerService);

  readonly typeView = inject(SERVICE_TYPE_VIEW) as ServiceTypeView<T>;

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly type = this.typeView.type;

  readonly view = polled<LoadedService<T>>(
    () =>
      forkJoin({
        service: this.typeView.load(this.id),
        status: this.serviceService.getServiceStatus(this.id),
        versions: this.serviceService
          .listServiceVersions(this.id, 0, WHOLE_LIST_PAGE_SIZE)
          .pipe(map((page) => page.items)),
      }),
    { service: null, status: null, versions: [] },
  );

  readonly service = computed(() => this.view.value().service);
  readonly status = computed(() => this.view.value().status);

  readonly versions = computed(() => sortedVersions(this.view.value().versions));

  readonly currentVersion = computed(() => newestVersion(this.view.value().versions));
}

export function injectServiceStore<T extends ViewableService>(): ServiceStore<T> {
  return inject(ServiceStore) as ServiceStore<T>;
}
