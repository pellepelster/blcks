import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';

import {
  DeploymentsControllerService,
  ErrorMessageResponse,
  ServerResponse,
  ServersControllerService,
  ServiceResponse,
  ServicesControllerService,
  ServiceVersionResponse,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';
import { LocalDateTimePipe, stepNav } from '../../shared';

const STEPS = ['Service', 'Version', 'Server'] as const;

@Component({
  selector: 'app-deployment-wizard',
  imports: [RouterLink, PageHeader, FormErrors, LocalDateTimePipe],
  templateUrl: './deployment-wizard.html',
  styleUrl: './deployment-wizard.css',
})
export class DeploymentWizard {
  private readonly deploymentService = inject(DeploymentsControllerService);
  private readonly servicesService = inject(ServicesControllerService);
  private readonly serversService = inject(ServersControllerService);
  private readonly router = inject(Router);

  protected readonly steps = STEPS;
  private readonly nav = stepNav(STEPS.length);
  protected readonly stepIndex = this.nav.index;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly servers = signal<ServerResponse[]>([]);

  protected readonly selectedService = signal<ServiceResponse | null>(null);
  protected readonly selectedServer = signal<ServerResponse | null>(null);

  protected readonly versions = signal<ServiceVersionResponse[]>([]);
  protected readonly versionsLoading = signal(false);
  // null means "deploy the current configuration" (used when a service has no stored versions).
  protected readonly selectedVersion = signal<number | null>(null);

  // Only servers attached to an environment can be a deployment target.
  protected readonly deployableServers = computed(() =>
    this.servers().filter((server) => !!server.environment),
  );

  protected readonly stepValid = computed(() => {
    switch (this.stepIndex()) {
      case 0:
        return this.selectedService() !== null;
      case 1:
        return this.versions().length === 0 || this.selectedVersion() !== null;
      case 2:
        return this.selectedServer() !== null;
      default:
        return false;
    }
  });

  protected readonly isFirst = this.nav.isFirst;
  protected readonly isLast = this.nav.isLast;

  constructor() {
    this.servicesService.list().subscribe({
      next: (services) => {
        this.services.set(services);
        this.loadServers();
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  private loadServers(): void {
    this.serversService.listServers().subscribe({
      next: (servers) => {
        this.servers.set(servers);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  protected selectService(service: ServiceResponse): void {
    if (this.selectedService()?.id === service.id) {
      return;
    }
    this.selectedService.set(service);
    this.versions.set([]);
    this.selectedVersion.set(null);
    this.versionsLoading.set(true);
    this.servicesService.getServiceVersions(service.id).subscribe({
      next: (versions) => {
        this.versions.set(versions);
        // Default to the newest stored version (the current configuration).
        const latest = versions.reduce<number | null>(
          (max, v) => (max === null || v.version > max ? v.version : max),
          null,
        );
        this.selectedVersion.set(latest);
        this.versionsLoading.set(false);
      },
      error: () => {
        this.versions.set([]);
        this.selectedVersion.set(null);
        this.versionsLoading.set(false);
      },
    });
  }

  protected selectVersion(version: number): void {
    this.selectedVersion.set(version);
  }

  protected selectServer(server: ServerResponse): void {
    this.selectedServer.set(server);
  }

  protected goTo(index: number): void {
    if (index <= this.stepIndex()) {
      this.stepIndex.set(index);
    }
  }

  protected next(): void {
    if (this.stepValid()) {
      this.nav.next();
    }
  }

  protected previous(): void {
    this.nav.previous();
  }

  protected submit(): void {
    const service = this.selectedService();
    const server = this.selectedServer();
    if (!service || !server || this.submitting()) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.deploymentService
      .createDeployment({
        service: service.id,
        server: server.id,
        version: this.selectedVersion() ?? undefined,
      })
      .subscribe({
        next: () => this.router.navigate(['/deployments']),
        error: (error: HttpErrorResponse) => {
          this.errors.set(toErrorMessages(error, 'Could not create deployment.'));
          this.submitting.set(false);
        },
      });
  }
}
