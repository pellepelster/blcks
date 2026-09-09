import { Component, computed, inject } from '@angular/core';

import { PageEnvironmentResponse, PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { injectServiceStore } from '../../services/service-store';
import { RequestState } from '../../shared';

/**
 * Where the page is reachable, one group per environment.
 *
 * Grouped rather than flat, because an address reaches one environment's content. The page's own
 * host serves the default environment, and every other one is reached through its connected
 * domains - see `CaddyProxyManager`. A mixed list would invite a reader to try a staging address
 * and be served production.
 *
 * An environment with no address is still listed, because its bucket takes a publish and saying so
 * tells the reader a domain is missing.
 */
@Component({
  selector: 'blcks-page-endpoints',
  imports: [RequestState],
  template: `
    <div class="page">
      <blcks-request-state
        [loading]="store.view.loading()"
        [error]="store.view.error()"
        [errorText]="t().pages.endpoints.errorText"
      >
        @if (environments().length) {
          <div class="card">
            <div class="card-body">
              <div class="label-mono">{{ t().pages.endpoints.servedAt }}</div>

              <dl class="detail-list endpoint-groups mt-3">
                @for (environment of environments(); track environment.environment.id) {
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
                }
              </dl>
            </div>
          </div>
        } @else {
          <p class="text-muted">{{ t().pages.endpoints.emptyText }}</p>
        }
      </blcks-request-state>
    </div>
  `,
})
export class PageEndpoints {
  protected readonly t = inject(Translations).messages;

  /** The page the view shell already read; this tab asks for nothing of its own. */
  protected readonly store = injectServiceStore<PageResponse>();

  /** Every environment of the tenant, each with the addresses it answers at. */
  protected readonly environments = computed<PageEnvironmentResponse[]>(
    () => this.store.service()?.environments ?? [],
  );
}
