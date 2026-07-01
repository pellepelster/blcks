import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServerResponse, ServersControllerService } from '../../api';
import { countSubtitle, formatDisk, formatMemory, load, ResourceListPage } from '../../shared';

@Component({
  selector: 'app-server-list',
  imports: [RouterLink, ResourceListPage],
  templateUrl: './server-list.html',
  styleUrl: './server-list.css',
})
export class ServerList {
  private readonly serverService = inject(ServersControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly servers = signal<ServerResponse[]>([]);

  protected readonly subtitle = computed(() =>
    this.loading() || this.loadError()
      ? 'provisioned servers'
      : countSubtitle(this.servers().length, 'server', 'servers'),
  );

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  constructor() {
    load(this.serverService.listServers(), {
      loading: this.loading,
      error: this.loadError,
      value: this.servers,
    });
  }
}
