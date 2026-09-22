import { Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';

import { DomainsControllerService, DomainVerifyResponse, ErrorMessageResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import {
  CopyButton,
  HealthColorPipe,
  HealthLabelPipe,
  loaded,
  LocalDateTimePipe,
  RequestState,
} from '../../shared';

/**
 * "Verify" tab of the domain view: whether the domain is verified, the DNS records it must carry,
 * and the latest per-record state. The TXT record is the proof of the domain and comes first; the
 * "Verify now" action asks the backend to look it up, and the domain is verified once it carries
 * the token. The address records make the domain reachable and feed its health, which the backend
 * re-checks periodically.
 */
@Component({
  selector: 'blcks-domain-verify',
  imports: [
    CopyButton,
    FormErrors,
    HealthColorPipe,
    HealthLabelPipe,
    LocalDateTimePipe,
    RequestState,
  ],
  template: `
    <div class="page page-full">
      <blcks-request-state
        [loading]="verification.loading()"
        [error]="verification.error()"
        [errorText]="t().domains.verify.errorText"
      >
        @if (verification.value(); as v) {
          <!-- the tab's own action keeps the right of its row (FRONTEND.md) -->
          <div class="d-flex justify-content-between align-items-start gap-3">
            <div>
              <div class="label-mono">{{ t().domains.verify.title }}</div>
              @if (v.verified) {
                <p class="small mt-2 mb-0 verification-state">
                  <span class="fw-semibold status-text-running">{{
                    t().domains.verification.verified
                  }}</span>
                  <span class="text-muted">
                    · {{ t().domains.verify.verifiedAt }} {{ v.verified | localDateTime }}</span
                  >
                </p>
              } @else {
                <p class="small mt-2 mb-0 verification-state">
                  <span class="fw-semibold status-text-failed">{{
                    t().domains.verification.pending
                  }}</span>
                  <span class="text-muted"> · {{ t().domains.verify.pendingHint }}</span>
                </p>
              }
            </div>
            @if (!v.verified) {
              <button
                type="button"
                class="btn btn-outline-secondary btn-sm flex-shrink-0 verify-button"
                [disabled]="verifying()"
                (click)="verify()"
              >
                {{ verifying() ? t().domains.verify.verifying : t().domains.verify.action }}
              </button>
            }
          </div>

          @if (errors().length) {
            <div class="mt-3">
              <blcks-form-errors [errors]="errors()" [includeFieldErrors]="true" />
            </div>
          }

          <p class="text-muted small mt-3 mb-3">{{ t().domains.verify.hint }}</p>
          <!-- the same table as every list: a card around it, headings as labels -->
          <div class="card table-responsive">
            <table class="table table-hover align-middle mb-0">
              <thead>
                <tr>
                  <th scope="col" class="label-mono">{{ t().common.column.type }}</th>
                  <th scope="col" class="label-mono">{{ t().domains.verify.record }}</th>
                  <th scope="col" class="label-mono">{{ t().common.column.value }}</th>
                  <th scope="col" class="label-mono">{{ t().domains.verify.found }}</th>
                  <th scope="col" class="label-mono">{{ t().common.column.status }}</th>
                </tr>
              </thead>
              <tbody>
                @for (entry of v.entries; track entry.type + entry.name + entry.expectedValue) {
                  <tr>
                    <td class="font-mono">{{ entry.type }}</td>
                    <td class="font-mono">{{ entry.name }}</td>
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
        }
      </blcks-request-state>
    </div>
  `,
})
export class DomainVerify {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly domains = inject(DomainsControllerService);

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The verification is its own read: the view shell holds the domain, not its DNS state. */
  protected readonly verification = loaded<DomainVerifyResponse | null>(
    this.domains.getDomainVerification(this.id),
    null,
  );

  protected readonly verifying = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  /**
   * Asks the backend to look the TXT record up. The answer carries the same records as the read
   * and the state after the attempt, so it replaces what the tab shows. A name another account
   * holds verified is refused, and the backend's message is shown as it arrived.
   */
  protected verify(): void {
    if (this.verifying()) {
      return;
    }

    this.verifying.set(true);
    this.errors.set([]);

    this.domains.verifyDomain(this.id).subscribe({
      next: (response) => {
        this.verifying.set(false);
        this.verification.value.set(response);
      },
      error: (error: HttpErrorResponse) => {
        this.verifying.set(false);
        this.errors.set(toErrorMessages(error, this.t().domains.verify.failed));
      },
    });
  }

  protected copyLabel(type: string): string {
    return this.translations.format(this.t().domains.verify.copyLabel, { type });
  }
}
