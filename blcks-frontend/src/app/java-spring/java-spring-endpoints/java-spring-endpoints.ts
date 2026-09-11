import { Component, computed, effect, inject, input } from '@angular/core';

import { JavaSpringEndpointResponse, JavaSpringResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { RequestState } from '../../shared';

/**
 * The "Endpoints" tab: where the application is reached, for the one environment the tab is about.
 *
 * The controller decides the address, by the rule that decides what the server serves, so this
 * renders what it was given: `https://<name>` where the provider hosts dns, and the server's own
 * address and port where it does not.
 *
 * Whoever hosts this reads the service and the state of that read, so the tab shows the same three
 * states either way.
 *
 * [environment] is the one environment this is about, for a host that already chose it. Left null,
 * the reader picks between the environments the application runs in - one at a time, because a url
 * reaches one environment and a mixed list invites a staging address to be read as production.
 */
@Component({
  selector: 'blcks-java-spring-endpoints',
  imports: [EnvironmentScope, RequestState],
  template: `
    <div class="page">
      <blcks-request-state
        [loading]="loading()"
        [error]="loadError()"
        [errorText]="t().javaSpring.endpoints.errorText"
      >
        <blcks-environment-scope
          [choice]="choice"
          [notDeployedText]="t().javaSpring.endpoints.notDeployedText"
        >
          @if (selected(); as endpoint) {
            <div class="card">
              <div class="card-body">
                <div class="label-mono">{{ t().javaSpring.endpoints.servedAt }}</div>

                <dl class="detail-list endpoint-groups mt-3">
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

  /** Which environment's url is shown; the answer carries one endpoint per environment. */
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
