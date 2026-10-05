import { Component, computed, effect, inject, input } from '@angular/core';

import { JavaSpringEndpointResponse, JavaSpringResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { RequestState } from '../../shared';

@Component({
  selector: 'blcks-java-spring-endpoints',
  imports: [EnvironmentScope, RequestState],
  template: `
    <div class="page page-full">
      <blcks-request-state
        [loading]="loading()"
        [error]="loadError()"
        [errorText]="t().common.endpoints.errorText"
      >
        <blcks-environment-scope [choice]="choice">
          @if (selected(); as endpoint) {
            <div class="card">
              <div class="card-body">
                <div class="label-mono">{{ t().common.column.servedAt }}</div>

                <dl class="detail-list endpoint-groups mt-3">
                  <dt class="label-mono">{{ endpoint.environmentName }}</dt>
                  <dd>
                    @if (endpoint.url) {
                      <a class="font-mono" [href]="endpoint.url" target="_blank" rel="noopener">{{
                        endpoint.url
                      }}</a>
                    } @else {
                      <span class="text-secondary">{{
                        t().javaSpring.endpoints.noAddressText
                      }}</span>
                    }
                  </dd>
                </dl>
              </div>
            </div>
          }
        </blcks-environment-scope>
      </blcks-request-state>
    </div>
  `,
})
export class JavaSpringEndpoints {
  protected readonly t = inject(Translations).messages;

  readonly service = input.required<JavaSpringResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);
  readonly environment = input<string | null>(null);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly selected = computed<JavaSpringEndpointResponse | null>(
    () =>
      this.service()?.endpoints.find(
        (endpoint) => endpoint.environmentId === this.choice.selected(),
      ) ?? null,
  );

  constructor() {
    effect(() => this.choice.fix(this.environment()));

    effect(() =>
      this.choice.set(
        (this.service()?.endpoints ?? []).map((endpoint) => ({
          deploymentId: endpoint.deployment,
          environmentId: endpoint.environmentId,
          environmentName: endpoint.environmentName,
          deployed: true,
        })),
      ),
    );
  }
}
