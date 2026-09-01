import { Component, Injectable } from '@angular/core';
import { FormControl } from '@angular/forms';
import { Observable, of } from 'rxjs';

import { DropdownChoice, EnvironmentEntityListConfigurationOption } from '../api';
import {
  EntitySource,
  EntitySourceRegistry,
  EnvironmentEntityListSelect,
  provideEntitySource,
} from '../dynamic-form';

const OPTION: EnvironmentEntityListConfigurationOption = {
  type: 'environmententitylist',
  attribute: 'domains',
  entity: 'domains',
  title: 'Domains',
  description: 'Custom domains serving this page, and the environment each is served in.',
  required: false,
  readonly: false,
};

/** Stands in for the backend: the tenant's domains. */
@Injectable()
class StubDomains implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([
      { label: 'example.com', name: 'domain-1' },
      { label: 'www.example.com', name: 'domain-2' },
      { label: 'staging.example.com', name: 'domain-3' },
    ]);
  }
}

/** Stands in for the backend: the tenant's environments. */
@Injectable()
class StubEnvironments implements EntitySource {
  choices(): Observable<DropdownChoice[]> {
    return of([
      { label: 'default', name: 'environment-1' },
      { label: 'staging', name: 'environment-2' },
    ]);
  }
}

/** Visual story for the environment entity list control, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-environment-entity-list-select-stories',
  imports: [EnvironmentEntityListSelect],
  // the registry is normally a root service reading the root injector's sources; provided
  // here it reads the stubs below it instead, which is what makes the story self-contained
  providers: [
    EntitySourceRegistry,
    StubDomains,
    StubEnvironments,
    provideEntitySource('domains', StubDomains),
    provideEntitySource('environments', StubEnvironments),
  ],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="environment-entity-list-select" class="mb-4">
        <h5>Assigned</h5>
        <p class="text-muted small">
          Two domains, each served in an environment of its own. A domain already taken is not
          offered in the other row.
        </p>
        <blcks-environment-entity-list-select
          [option]="option"
          [control]="assigned"
          field="domains"
        />
      </section>
      <section data-story="environment-entity-list-select-empty" class="mb-4">
        <h5>Nothing assigned yet</h5>
        <p class="text-muted small">The empty state, and the button that opens the first row.</p>
        <blcks-environment-entity-list-select [option]="option" [control]="empty" field="domains" />
      </section>
      <section data-story="environment-entity-list-select-errors">
        <h5>Rejected by the server</h5>
        <p class="text-muted small">A row the backend refused, reported under the control.</p>
        <blcks-environment-entity-list-select
          [option]="option"
          [control]="rejected"
          field="domains"
          [errors]="errors"
        />
      </section>
    </div>
  `,
})
export class EnvironmentEntityListSelectStories {
  protected readonly option = OPTION;

  protected readonly assigned = new FormControl<unknown>([
    { entity: 'domain-1', environment: 'environment-1' },
    { entity: 'domain-3', environment: 'environment-2' },
  ]);
  protected readonly empty = new FormControl<unknown>([]);
  protected readonly rejected = new FormControl<unknown>([
    { entity: 'domain-2', environment: 'environment-1' },
  ]);

  protected readonly errors = [
    {
      code: 'DOMAIN_IN_USE',
      field: 'domains',
      message: "'www.example.com' is already connected to another service",
    },
  ];
}
