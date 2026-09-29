import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ServerMaintenanceResponse, ServersControllerService } from '../../api';
import { Translations } from '../../i18n';
import { loaded, LocalDateTimePipe, RequestState } from '../../shared';

/**
 * The "Maintenance" tab of a server's view: the kernel the server runs and the kernel it has
 * installed, which differ until the server reboots after an update.
 *
 * The controller asks the server with needrestart and keeps the answer in memory only, so a server
 * that was not checked since the start of the controller says so rather than showing a kernel.
 */
@Component({
  selector: 'blcks-server-maintenance-tab',
  imports: [RequestState, LocalDateTimePipe],
  templateUrl: './server-maintenance-tab.html',
})
export class ServerMaintenanceTab {
  private readonly serversService = inject(ServersControllerService);
  protected readonly t = inject(Translations).messages;

  private readonly serverId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly maintenance = loaded<ServerMaintenanceResponse | null>(
    this.serversService.getServerMaintenance(this.serverId),
    null,
  );

  protected readonly Status = ServerMaintenanceResponse.StatusEnum;
}
