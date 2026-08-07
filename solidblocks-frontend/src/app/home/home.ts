import { Component, inject, signal } from '@angular/core';

import { TenantsControllerService, TenantStatusResponse } from '../api';
import { PageHeader } from '../page-header/page-header';
import { ServiceListOverview } from '../services/service-list-overview/service-list-overview';
import { EntityStatus, poll } from '../shared';

@Component({
  selector: 'app-home',
  imports: [PageHeader, EntityStatus, ServiceListOverview],
  templateUrl: './home.html',
  styleUrl: './home.css',
})
export class Home {
  private readonly tenantsService = inject(TenantsControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly tenantStatus = signal<TenantStatusResponse | undefined>(undefined);

  constructor() {
    poll(() => this.tenantsService.getTenantStatus(), 10_000, {
      loading: this.loading,
      error: this.loadError,
      value: this.tenantStatus,
    });
  }
}
