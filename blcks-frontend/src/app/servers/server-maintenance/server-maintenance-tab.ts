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

/**
 * The "Maintenance" tab of a server's view: the kernel the server runs and the kernel it has
 * installed, which differ until the server reboots after an update.
 *
 * The controller asks the server with needrestart and keeps the answer in memory only, so a server
 * that was not checked since the start of the controller says so rather than showing a kernel.
 *
 * A server whose environment has a maintenance window is restarted in it on its own, so the tab
 * shows when the next window opens. Without a window, a restart the server needs is asked for
 * here, with the trigger button; the backend says when that is possible (`canTrigger`).
 */
@Component({
  selector: 'blcks-server-maintenance-tab',
  imports: [RequestState, LocalDateTimePipe, FormErrors, RouterLink],
  templateUrl: './server-maintenance-tab.html',
})
export class ServerMaintenanceTab {
  private readonly serversService = inject(ServersControllerService);
  /** The server the view read; see FRONTEND.md, "A view shares its entity with its tabs". */
  private readonly store = inject(ServerStore);
  protected readonly t = inject(Translations).messages;

  private readonly serverId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly maintenance = loaded<ServerMaintenanceResponse | null>(
    this.serversService.getServerMaintenance(this.serverId),
    null,
  );

  protected readonly Status = ServerMaintenanceResponse.StatusEnum;

  /**
   * The environment of the server, whose maintenance window tab the reboot message links to;
   * undefined for a server of no environment, or until the view read the server.
   */
  protected readonly environmentId = computed(() => this.store.server.value()?.environmentId);

  protected readonly triggering = signal(false);
  /** Set once a restart was requested, until the tab is left. */
  protected readonly triggered = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected trigger(): void {
    this.triggering.set(true);
    this.errors.set([]);

    this.serversService.triggerServerMaintenance(this.serverId).subscribe({
      next: (answer) => {
        // the restart runs in the background; the button goes, the tab says it was requested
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
