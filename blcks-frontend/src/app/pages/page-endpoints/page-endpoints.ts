import { Component, computed, inject } from '@angular/core';

import { PageEnvironmentResponse, PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { injectServiceStore } from '../../services/service-store';

/**
 * Where the page is reachable, one group per environment.
 *
 * Grouped and not one flat list, because an address does not reach "the page": it reaches one
 * environment's content. The page's own host serves the tenant's default environment, and every
 * other environment is reached through the domains connected to it - see `CaddyProxyManager`,
 * which routes exactly that way. A list that mixed them would invite a reader to try a staging
 * address and be served production.
 *
 * An environment with no address at all is still listed: its bucket can be published to, and
 * saying so is what tells the reader a domain is what is missing.
 */
@Component({
  selector: 'blcks-page-endpoints',
  template: `
    <div class="page">
      @if (store.view.loading()) {
        <p class="text-muted">{{ t().common.loading }}</p>
      } @else if (store.view.error()) {
        <div class="alert alert-danger" role="alert">{{ t().pages.endpoints.errorText }}</div>
      } @else if (environments().length) {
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
