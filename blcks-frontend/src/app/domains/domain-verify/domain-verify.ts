import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainsControllerService, DomainVerifyResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton, HealthColorPipe, HealthLabelPipe, loaded, RequestState } from '../../shared';

/**
 * "Verify" tab of the domain view: the DNS records the domain must point to
 * and the latest per-record verification state (re-checked periodically by
 * the backend).
 */
@Component({
  selector: 'blcks-domain-verify',
  imports: [CopyButton, HealthColorPipe, HealthLabelPipe, RequestState],
  template: `
    <div class="page">
      <blcks-request-state
        [loading]="verification.loading()"
        [error]="verification.error()"
        [errorText]="t().domains.verify.errorText"
      >
        @if (verification.value(); as v) {
          <div class="card">
            <div class="card-body">
              <div class="label-mono">{{ t().domains.verify.title }}</div>

              <p class="text-muted small mt-3 mb-2">{{ t().domains.verify.hint }}</p>
              <table class="table align-middle mb-0">
                <thead>
                  <tr>
                    <th>{{ t().common.column.type }}</th>
                    <th>{{ t().common.column.value }}</th>
                    <th>{{ t().domains.verify.found }}</th>
                    <th>{{ t().common.column.status }}</th>
                  </tr>
                </thead>
                <tbody>
                  @for (entry of v.entries; track entry.type + entry.expectedValue) {
                    <tr>
                      <td class="font-mono">{{ entry.type }}</td>
                      <td>
                        <span class="font-mono fw-semibold" #value>{{ entry.expectedValue }}</span>
                        <blcks-copy-button
                          class="ms-2"
                          [text]="entry.expectedValue"
                          [selectTarget]="value"
                          [label]="copyLabel(entry.type)"
                        />
                      </td>
                      <td class="font-mono">
                        {{ entry.actualValues.length ? entry.actualValues.join(', ') : '-' }}
                      </td>
                      <td>
                        <span class="font-mono fw-semibold" [class]="entry.health | healthColor">{{
                          entry.health | healthLabel
                        }}</span>
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
        }
      </blcks-request-state>
    </div>
  `,
})
export class DomainVerify {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** The verification is its own read: the view shell holds the domain, not its DNS state. */
  protected readonly verification = loaded<DomainVerifyResponse | null>(
    inject(DomainsControllerService).getDomainVerification(
      inject(ActivatedRoute).snapshot.paramMap.get('id')!,
    ),
    null,
  );

  protected copyLabel(type: string): string {
    return this.translations.format(this.t().domains.verify.copyLabel, { type });
  }
}
