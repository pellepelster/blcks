import { Component, computed, inject, input } from '@angular/core';

import { JavaSpringEndpointResponse, JavaSpringResponse } from '../../api';
import { Translations } from '../../i18n';

/**
 * "Endpoints" tab: where the application is reached, one row per environment it runs in.
 *
 * The address is the controller's to decide - the same rule that decides what the machine was
 * told to serve - so this only renders what it was given. It is `https://<name>` where the
 * provider hosts dns for the service's own name, and the machine's own address and port where it
 * does not, which is what a local libvirt rollout gets.
 *
 * The service is read by whoever hosts this - a service view has it in its store, a deployment
 * view reads it for the rollout it is about - and so is the state of that read, so the tab shows
 * the same three states either way without knowing which of them it is in.
 *
 * [environment] is the one environment this is about, for a host that has already chosen it: a
 * deployment runs in exactly one and its page says which. Left null, every environment is listed.
 */
@Component({
  selector: 'blcks-java-spring-endpoints',
  template: `
    <div class="page">
      @if (loading()) {
        <p class="text-muted">{{ t().common.loading }}</p>
      } @else if (loadError()) {
        <div class="alert alert-danger" role="alert">{{ t().javaSpring.endpoints.errorText }}</div>
      } @else if (endpoints().length) {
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
                    <span class="text-secondary">{{ t().javaSpring.endpoints.noAddressText }}</span>
                  }
                </dd>
              }
            </dl>
          </div>
        </div>
      } @else {
        <p class="text-muted">{{ t().javaSpring.endpoints.notDeployedText }}</p>
      }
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
