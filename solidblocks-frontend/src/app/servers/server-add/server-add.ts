import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServersControllerService, ServerTypeResponse } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';

interface ProviderGroup {
  providerType: string;
  serverTypes: ServerTypeResponse[];
}

@Component({
  selector: 'app-server-add',
  imports: [RouterLink, PageHeader, FormErrors],
  templateUrl: './server-add.html',
  styleUrl: './server-add.css',
})
export class ServerAdd {
  private readonly serverService = inject(ServersControllerService);
  private readonly router = inject(Router);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly selected = signal<ServerTypeResponse | null>(null);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly serverTypes = signal<ServerTypeResponse[]>([]);
  private readonly missingLogos = signal<ReadonlySet<string>>(new Set());

  protected readonly groups = computed<ProviderGroup[]>(() => {
    const byProvider = new Map<string, ServerTypeResponse[]>();
    for (const serverType of this.serverTypes()) {
      const group = byProvider.get(serverType.providerType) ?? [];
      group.push(serverType);
      byProvider.set(serverType.providerType, group);
    }
    return [...byProvider.entries()]
      .map(([providerType, serverTypes]) => ({ providerType, serverTypes }))
      .sort((a, b) => a.providerType.localeCompare(b.providerType));
  });

  constructor() {
    this.serverService.listServerTypes().subscribe({
      next: (serverTypes) => {
        this.serverTypes.set(serverTypes);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  protected logoUrl(providerType: string): string {
    return `providers/${providerType}.png`;
  }

  protected hasLogo(providerType: string): boolean {
    return !this.missingLogos().has(providerType);
  }

  protected hideLogo(providerType: string): void {
    this.missingLogos.update((logos) => new Set(logos).add(providerType));
  }

  protected select(serverType: ServerTypeResponse): void {
    this.selected.set(serverType);
  }

  protected cancel(): void {
    if (this.submitting()) {
      return;
    }
    this.selected.set(null);
  }

  protected confirm(): void {
    const serverType = this.selected();
    if (!serverType || this.submitting()) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.serverService.createServer({ serverType: serverType.name }).subscribe({
      next: () => this.router.navigate(['/servers']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, 'Could not create server.'));
        this.submitting.set(false);
        this.selected.set(null);
      },
    });
  }

  protected formatMemory(megabytes: number): string {
    return `${megabytes / 1024} GB`;
  }

  protected formatDisk(serverType: ServerTypeResponse): string {
    return `${serverType.diskSize} GB ${serverType.diskType.toUpperCase()}`;
  }
}
