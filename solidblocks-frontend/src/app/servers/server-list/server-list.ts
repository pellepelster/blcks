import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServerResponse, ServersControllerService } from '../../api';
import { PageHeader } from '../../page-header/page-header';

@Component({
  selector: 'app-server-list',
  imports: [RouterLink, PageHeader],
  templateUrl: './server-list.html',
  styleUrl: './server-list.css',
})
export class ServerList {
  private readonly serverService = inject(ServersControllerService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly servers = signal<ServerResponse[]>([]);

  protected readonly subtitle = computed(() => {
    if (this.loading() || this.loadError()) {
      return 'provisioned servers';
    }
    const count = this.servers().length;
    return `${count} ${count === 1 ? 'server' : 'servers'}`;
  });

  constructor() {
    this.serverService.listServers().subscribe({
      next: (servers) => {
        this.servers.set(servers);
        this.loadError.set(false);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  protected formatMemory(megabytes: number): string {
    return `${megabytes / 1024} GB`;
  }

  protected formatDisk(server: ServerResponse): string {
    return `${server.diskSize} GB ${server.diskType.toUpperCase()}`;
  }
}
