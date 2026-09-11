import { Component, computed, effect, inject, input } from '@angular/core';

import { PageEnvironmentResponse, PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { RequestState } from '../../shared';
import { pageEnvironments } from '../page-environments';

/**
 * Where the page is reachable, for the one environment the tab is about.
 *
 * One environment at a time rather than every one at once, because an address reaches one
 * environment's content: the page's own host serves the default environment, and every other one is
 * reached through its connected domains - see `CaddyProxyManager`. A mixed list would invite a
 * reader to try a staging address and be served production.
 *
 * Every environment of the tenant is offered, not only the ones the page runs in: the address of an
 * environment exists before the first rollout, and saying so tells the reader what is still missing
 * - a rollout, or a domain.
 *
 * Whoever hosts this reads the page and the state of that read, so the tab shows the same three
 * states either way. [environment] is the one environment this is about, for a host that already
 * chose it; left null, the reader picks.
 */
@Component({
  selector: 'blcks-page-endpoints',
  imports: [EnvironmentScope, RequestState],
  template: `
    <div class="page">
      <blcks-request-state
        [loading]="loading()"
        [error]="loadError()"
        [errorText]="t().pages.endpoints.errorText"
      >
        @if (page()) {
          <blcks-environment-scope
            [choice]="choice"
            [notDeployedText]="t().pages.endpoints.notDeployed"
          >
            @if (selected(); as environment) {
              <div class="card">
                <div class="card-body">
                  <div class="label-mono">{{ t().pages.endpoints.servedAt }}</div>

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
                        <!-- The address exists before the first rollout: it answers a maintenance
                             page until there is something to serve. -->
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

  /** Which environment's addresses are shown; every environment of the tenant is offered. */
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
