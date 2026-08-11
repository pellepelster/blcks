import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  ErrorMessageResponse,
  ServerResponse,
  ServersControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { formatDisk, formatMemory, load, ResourceListPage } from '../../shared';

@Component({
  selector: 'blcks-server-list',
  imports: [RouterLink, ResourceListPage, FormErrors],
  templateUrl: './server-list.html',
})
export class ServerList {
  private readonly serverService = inject(ServersControllerService);
  private readonly deploymentService = inject(DeploymentsControllerService);
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly servers = signal<ServerResponse[]>([]);
  protected readonly deployments = signal<DeploymentResponse[]>([]);

  protected readonly assigning = signal<ServerResponse | null>(null);
  protected readonly selectedDeployment = signal<DeploymentResponse | null>(null);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().servers.list;
    return this.loading() || this.loadError()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.servers().length);
  });

  // Active deployments in the environment of the server being assigned.
  protected readonly candidateDeployments = computed(() => {
    const server = this.assigning();
    if (!server?.environmentId) {
      return [];
    }
    return this.deployments().filter(
      (deployment) =>
        !deployment.supersededBy && deployment.environment.id === server.environmentId,
    );
  });

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  constructor() {
    load(this.serverService.listServers(), {
      loading: this.loading,
      error: this.loadError,
      value: this.servers,
    });
    this.deploymentService.listDeployments().subscribe({
      next: (deployments) => this.deployments.set(deployments),
    });
  }

  protected openAssign(server: ServerResponse): void {
    this.errors.set([]);
    this.selectedDeployment.set(null);
    this.assigning.set(server);
  }

  protected cancelAssign(): void {
    if (this.submitting()) {
      return;
    }
    this.assigning.set(null);
  }

  protected selectDeployment(deployment: DeploymentResponse): void {
    this.selectedDeployment.set(deployment);
  }

  protected confirmAssign(): void {
    const server = this.assigning();
    const deployment = this.selectedDeployment();
    if (!server || !deployment || this.submitting()) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.serverService.assignServerDeployment(server.id, { deployment: deployment.id }).subscribe({
      next: () => {
        this.submitting.set(false);
        this.assigning.set(null);
        this.reload();
      },
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().servers.list.assign.failed));
        this.submitting.set(false);
      },
    });
  }

  protected unassign(server: ServerResponse): void {
    if (this.submitting()) {
      return;
    }
    this.submitting.set(true);
    this.serverService.unassignServerDeployment(server.id).subscribe({
      next: () => {
        this.submitting.set(false);
        this.reload();
      },
      error: () => this.submitting.set(false),
    });
  }

  private reload(): void {
    this.serverService.listServers().subscribe({
      next: (servers) => this.servers.set(servers),
    });
    this.deploymentService.listDeployments().subscribe({
      next: (deployments) => this.deployments.set(deployments),
    });
  }

  protected versionLabel(deployment: DeploymentResponse): string {
    return deployment.version === undefined
      ? this.t().servers.list.assign.currentVersion
      : `v${deployment.version}`;
  }

  /** Fills the `{name}` placeholder of a message that names a server. */
  protected withServer(message: string, name: string): string {
    return this.translations.format(message, { name });
  }
}
