import { Component, inject } from '@angular/core';

import { Translations } from '../../i18n';
import { RequestState } from '../../shared';
import { DomainStore } from '../domain-store';

@Component({
  selector: 'blcks-domain-configuration',
  imports: [RequestState],
  template: `
    <div class="page page-full">
      <blcks-request-state
        [loading]="domain.loading()"
        [error]="domain.error()"
        [errorText]="t().domains.view.errorText"
      >
        @if (domain.value(); as d) {
          <div class="card">
            <div class="card-body">
              <div class="label-mono">{{ t().common.column.name }}</div>
              <div class="font-mono fw-semibold">{{ d.name }}</div>
              <p class="text-muted small mb-0 mt-3">{{ t().domains.configuration.immutable }}</p>
            </div>
          </div>
        }
      </blcks-request-state>
    </div>
  `,
})
export class DomainConfiguration {
  protected readonly t = inject(Translations).messages;

  protected readonly domain = inject(DomainStore).domain;
}
