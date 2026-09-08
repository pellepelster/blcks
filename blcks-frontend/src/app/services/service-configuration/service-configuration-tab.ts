import { Component, computed, inject } from '@angular/core';
import { of } from 'rxjs';

import { ServiceLoader } from '../editable-service';
import { ServiceStore } from '../service-store';
import { ServiceView } from '../service-view/service-view';

/**
 * The "Configuration" tab of a service's view: the generic read-only {@link ServiceView} over the
 * service the shell already read, seen the way the type's {@link ServiceTypeView} says a reader
 * should see it. Rendered once the read is in - the view is handed the answer, not asked to read
 * it again (FRONTEND.md, "Do not request the same entity twice").
 */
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

  /** A new loader per answer, which is what makes the view render a service read again. */
  protected readonly load = computed<ServiceLoader | null>(() => {
    const service = this.store.service();
    if (!service) {
      return null;
    }
    const shown = this.store.typeView.forConfiguration?.(service) ?? service;
    return () => of(shown);
  });
}
