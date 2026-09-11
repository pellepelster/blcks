import { Component, Signal, signal } from '@angular/core';
import { FormControl } from '@angular/forms';
import { of } from 'rxjs';

import { ServiceLinkConfigurationOption, ServicesControllerService } from '../api';
import { DynamicFormModel, ServiceLinkSelect } from '../dynamic-form';

const OPTION: ServiceLinkConfigurationOption = {
  type: 'servicelink',
  attribute: 'links',
  targetTypes: ['postgresql-standalone'],
  title: 'Links',
  description:
    'Services this application is handed connection details of, as environment variables.',
  required: false,
  readonly: false,
};

/** Stands in for the backend: the tenant's services and what a link to each exports. */
class StubServices {
  /** The paged shape the control reads, so the stub answers what the client answers. */
  listServices() {
    const items = [
      { id: 'app-1', name: 'shop', type: 'java-spring' },
      { id: 'db-1', name: 'database-1', type: 'postgresql-standalone' },
      { id: 'db-2', name: 'database-2', type: 'postgresql-standalone' },
      { id: 'site-1', name: 'site', type: 'pages' },
    ];
    return of({ items, total: items.length, page: 0, pageSize: items.length });
  }

  listServiceLinkVariables(id: string) {
    const name = id === 'db-1' ? 'DATABASE_1' : 'DATABASE_2';
    return of([
      {
        id: 'connection',
        title: 'Connection',
        description: 'Where the instance listens.',
        variables: [
          { name: `BLCKS_${name}_HOST`, description: 'The address of the machine.', secret: false },
          {
            name: `BLCKS_${name}_PORT`,
            description: 'The port the instance listens on.',
            secret: false,
          },
        ],
      },
      {
        id: 'admin',
        title: 'Superuser',
        description: 'The account blcks makes databases and roles with.',
        variables: [
          {
            name: `BLCKS_${name}_ADMIN_USER`,
            description: 'The name of the superuser.',
            secret: false,
          },
          { name: `BLCKS_${name}_ADMIN_PASSWORD`, description: 'The password.', secret: true },
        ],
      },
      {
        id: 'database:orders',
        title: "Database 'orders'",
        description: 'The database and its owner.',
        variables: [
          {
            name: `BLCKS_${name}_ORDERS_DATABASE`,
            description: 'The name of the database.',
            secret: false,
          },
          { name: `BLCKS_${name}_ORDERS_USER`, description: 'The owner.', secret: false },
          {
            name: `BLCKS_${name}_ORDERS_PASSWORD`,
            description: 'The password of the owner.',
            secret: true,
          },
        ],
      },
    ]);
  }
}

/** Visual story for the service link control, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-service-link-select-stories',
  imports: [ServiceLinkSelect],
  providers: [
    { provide: ServicesControllerService, useClass: StubServices },
    { provide: DynamicFormModel, useExisting: ServiceLinkSelectStories },
  ],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="service-link-select" class="mb-4">
        <h5>Linked</h5>
        <blcks-service-link-select [option]="option" [control]="linked" field="links" />
      </section>
      <section data-story="service-link-select-empty">
        <h5>Nothing linked yet</h5>
        <blcks-service-link-select [option]="option" [control]="empty" field="links" />
      </section>
    </div>
  `,
})
export class ServiceLinkSelectStories implements DynamicFormModel {
  protected readonly option = OPTION;
  protected readonly linked = new FormControl<unknown>([
    { service: 'db-1', groups: ['connection', 'database:orders'] },
  ]);
  protected readonly empty = new FormControl<unknown>([]);

  readonly model: Signal<Record<string, unknown>> = signal({});
  readonly serviceType = signal('java-spring');
  readonly serviceId = signal<string | undefined>('app-1');
}
