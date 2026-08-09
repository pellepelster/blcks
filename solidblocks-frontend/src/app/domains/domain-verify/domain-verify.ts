import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainsControllerService, DomainVerifyResponse } from '../../api';
import { HealthColorPipe } from '../../shared';

/**
 * "Verify" tab of the domain view: the DNS records the domain must point to
 * and the latest verification result (the domain's health, re-checked
 * periodically by the backend).
 */
@Component({
  selector: 'app-domain-verify',
  imports: [HealthColorPipe],
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">Could not load the verification state.</div>
      } @else if (verification(); as v) {
        <div class="card">
          <div class="card-body">
            <div class="label-mono">Verification</div>
            <div class="font-mono fw-semibold" [class]="v.health | healthColor">{{ v.health }}</div>

            <p class="text-muted small mt-3 mb-2">
              Create an A record for the domain pointing to
              {{ v.ipAddresses.length === 1 ? 'this address' : 'these addresses' }}. The DNS is
              re-checked periodically.
            </p>
            <ul class="list-unstyled mb-0">
              @for (address of v.ipAddresses; track address) {
                <li class="font-mono fw-semibold">{{ address }}</li>
              }
            </ul>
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
