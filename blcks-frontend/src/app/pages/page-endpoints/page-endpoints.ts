import { Component, computed, effect, inject, input } from '@angular/core';

import { PageEnvironmentResponse, PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { RequestState } from '../../shared';
import { pageEnvironments } from '../page-environments';

@Component({
  selector: 'blcks-page-endpoints',
  imports: [EnvironmentScope, RequestState],
  template: `
    <div class="page page-full">
      <blcks-request-state
        [loading]="loading()"
        [error]="loadError()"
        [errorText]="t().common.endpoints.errorText"
      >
        @if (page()) {
          <blcks-environment-scope [choice]="choice">
            @if (selected(); as environment) {
              <div class="card">
                <div class="card-body">
                  <div class="label-mono">{{ t().common.column.servedAt }}</div>

                  <dl class="detail-list endpoint-groups mt-3">
                    <dt class="label-mono">{{ environment.environment.name }}</dt>
                    <dd>
                      @if (environment.endpoints.length) {
                        @for (endpoint of environment.endpoints; track endpoint) {
                          <div>
                            <a class="font-mono" [href]="endpoint" target="_blank" rel="noopener">{{
                              endpoint
                            }}</a>
                          </div>
                        }
                        @if (!environment.deployed) {
                          <div class="small text-secondary">
                            {{ t().pages.endpoints.notDeployedText }}
                          </div>
                        }
                      } @else {
                        <span class="text-secondary">{{ t().pages.endpoints.noAddressText }}</span>
                      }
                    </dd>
                  </dl>
                </div>
              </div>
            } @else {
              <p class="text-muted">{{ t().pages.endpoints.emptyText }}</p>
            }
          </blcks-environment-scope>
        }
      </blcks-request-state>
    </div>
  `,
})
export class PageEndpoints {
  protected readonly t = inject(Translations).messages;

  readonly page = input.required<PageResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);
  readonly environment = input<string | null>(null);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly selected = computed<PageEnvironmentResponse | null>(
    () =>
      this.page()?.environments.find((entry) => entry.environment.id === this.choice.selected()) ??
      null,
  );

  constructor() {
    effect(() => this.choice.fix(this.environment()));
    effect(() => this.choice.set(pageEnvironments(this.page())));
  }
}
