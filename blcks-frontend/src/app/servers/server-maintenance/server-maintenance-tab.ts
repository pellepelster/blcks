import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  ErrorMessageResponse,
  ServerMaintenanceResponse,
  ServersControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { loaded, LocalDateTimePipe, RequestState } from '../../shared';
import { ServerStore } from '../server-store';

@Component({
  selector: 'blcks-server-maintenance-tab',
  imports: [RequestState, LocalDateTimePipe, FormErrors, RouterLink],
  templateUrl: './server-maintenance-tab.html',
})
export class ServerMaintenanceTab {
  private readonly serversService = inject(ServersControllerService);
  private readonly store = inject(ServerStore);
  protected readonly t = inject(Translations).messages;

  private readonly serverId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly maintenance = loaded<ServerMaintenanceResponse | null>(
    this.serversService.getServerMaintenance(this.serverId),
    null,
  );

  protected readonly Status = ServerMaintenanceResponse.StatusEnum;

  protected readonly environmentId = computed(() => this.store.server.value()?.environmentId);

  protected readonly triggering = signal(false);
  protected readonly triggered = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected trigger(): void {
    this.triggering.set(true);
    this.errors.set([]);

    this.serversService.triggerServerMaintenance(this.serverId).subscribe({
      next: (answer) => {
        this.maintenance.value.set({ ...answer, canTrigger: false });
        this.triggered.set(true);
        this.triggering.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().servers.view.maintenance.triggerFailed));
        this.triggering.set(false);
      },
    });
  }
}
