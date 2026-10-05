import { Component, computed, inject } from '@angular/core';
import { of } from 'rxjs';

import { ServiceLoader } from '../editable-service';
import { ServiceStore } from '../service-store';
import { ServiceView } from '../service-view/service-view';

@Component({
  selector: 'blcks-service-configuration-tab',
  imports: [ServiceView],
  template: `
    @if (load(); as load) {
      <blcks-service-view [expectedType]="store.type" [load]="load" />
    }
  `,
})
export class ServiceConfigurationTab {
  protected readonly store = inject(ServiceStore);

  protected readonly load = computed<ServiceLoader | null>(() => {
    const service = this.store.service();
    if (!service) {
      return null;
    }
    const shown = this.store.typeView.forConfiguration?.(service) ?? service;
    return () => of(shown);
  });
}
