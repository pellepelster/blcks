import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainsControllerService, DomainVerifyResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton, HealthColorPipe, HealthLabelPipe } from '../../shared';

/**
 * "Verify" tab of the domain view: the DNS records the domain must point to
 * and the latest per-record verification state (re-checked periodically by
 * the backend).
 */
@Component({
  selector: 'blcks-domain-verify',
  imports: [CopyButton, HealthColorPipe, HealthLabelPipe],
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">{{ t().domains.verify.errorText }}</div>
      } @else if (verification(); as v) {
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
    </div>
  `,
})
export class DomainVerify {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly domainsService = inject(DomainsControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly verification = signal<DomainVerifyResponse | null>(null);
  protected readonly loadError = signal(false);

  constructor() {
    this.domainsService.getDomainVerification(this.id).subscribe({
      next: (verification) => this.verification.set(verification),
      error: () => this.loadError.set(true),
    });
  }

  protected copyLabel(type: string): string {
    return this.translations.format(this.t().domains.verify.copyLabel, { type });
  }
}
