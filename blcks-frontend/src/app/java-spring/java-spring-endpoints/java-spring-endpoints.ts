import { Component, computed, inject, input } from '@angular/core';

import { JavaSpringEndpointResponse, JavaSpringResponse } from '../../api';
import { Translations } from '../../i18n';
import { RequestState } from '../../shared';

/**
 * The "Endpoints" tab: where the application is reached, one row per environment it runs in.
 *
 * The controller decides the address, by the rule that decides what the server serves, so this
 * renders what it was given: `https://<name>` where the provider hosts dns, and the server's own
 * address and port where it does not.
 *
 * Whoever hosts this reads the service and the state of that read, so the tab shows the same three
 * states either way.
 *
 * [environment] is the one environment this is about, for a host that already chose it. Left null,
 * every environment is listed.
 */
@Component({
  selector: 'blcks-java-spring-endpoints',
  imports: [RequestState],
  template: `
    <div class="page">
      <blcks-request-state
        [loading]="loading()"
        [error]="loadError()"
        [errorText]="t().javaSpring.endpoints.errorText"
      >
        @if (endpoints().length) {
          <div class="card">
            <div class="card-body">
              <div class="label-mono">{{ t().javaSpring.endpoints.servedAt }}</div>

              <dl class="detail-list endpoint-groups mt-3">
                @for (endpoint of endpoints(); track endpoint.deployment) {
                  <dt class="label-mono">{{ endpoint.environmentName }}</dt>
                  <dd>
                    @if (endpoint.url) {
                      <a class="font-mono" [href]="endpoint.url" target="_blank" rel="noopener">{{
                        endpoint.url
                      }}</a>
                    } @else {
                      <!-- No public port, or a machine that has not reported its address yet. -->
                      <span class="text-secondary">{{
                        t().javaSpring.endpoints.noAddressText
                      }}</span>
                    }
                  </dd>
                }
              </dl>
            </div>
          </div>
        } @else {
          <p class="text-muted">{{ t().javaSpring.endpoints.notDeployedText }}</p>
        }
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

  /** Every environment the service runs in, or the one the host named. */
  protected readonly endpoints = computed<JavaSpringEndpointResponse[]>(() => {
    const all = this.service()?.endpoints ?? [];
    const environment = this.environment();
    return environment === null ? all : all.filter((it) => it.environmentId === environment);
  });
}
