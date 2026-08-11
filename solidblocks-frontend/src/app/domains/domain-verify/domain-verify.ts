import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainsControllerService, DomainVerifyResponse } from '../../api';
import { CopyButton, HealthColorPipe } from '../../shared';

/**
 * "Verify" tab of the domain view: the DNS records the domain must point to
 * and the latest per-record verification state (re-checked periodically by
 * the backend).
 */
@Component({
  selector: 'blcks-domain-verify',
  imports: [CopyButton, HealthColorPipe],
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">Could not load the verification state.</div>
      } @else if (verification(); as v) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">Verification</div>

            <p class="text-muted small mt-3 mb-2">
              Create these DNS records for the domain. The DNS is re-checked periodically.
            </p>
            <table class="table align-middle mb-0">
              <thead>
                <tr>
                  <th>Type</th>
                  <th>Value</th>
                  <th>Found</th>
                  <th>Status</th>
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
                        [label]="'the ' + entry.type + ' record value'"
                      />
                    </td>
                    <td class="font-mono">
                      {{ entry.actualValues.length ? entry.actualValues.join(', ') : '-' }}
                    </td>
                    <td>
                      <span class="font-mono fw-semibold" [class]="entry.health | healthColor">{{
                        entry.health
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
}
