import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { forkJoin, map } from 'rxjs';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  EnvironmentResponse,
  EnvironmentsControllerService,
  ErrorMessageResponse,
  ServersControllerService,
  ServiceResponse,
  ServicesControllerService,
  ServiceVersionResponse,
  ServerTypeResponse,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { newestVersion } from '../../services/service-versions';
import {
  LocalDateTimePipe,
  RequestState,
  ServerTypePicker,
  ServiceTypeLabelPipe,
  WHOLE_LIST_PAGE_SIZE,
  WizardShell,
  loaded,
  stepNav,
  type ServerTypeOption,
} from '../../shared';

@Component({
  selector: 'blcks-deployment-wizard',
  imports: [
    RouterLink,
    PageHeader,
    FormErrors,
    LocalDateTimePipe,
    RequestState,
    WizardShell,
    ServerTypePicker,
    ServiceTypeLabelPipe,
  ],
  templateUrl: './deployment-wizard.html',
})
export class DeploymentWizard {
  protected readonly t = inject(Translations).messages;

  private readonly deploymentService = inject(DeploymentsControllerService);
  private readonly servicesService = inject(ServicesControllerService);
  private readonly environmentsService = inject(EnvironmentsControllerService);
  private readonly serversService = inject(ServersControllerService);
  private readonly router = inject(Router);

  protected readonly steps = computed(() => {
    const step = this.t().common.column;
    const steps = [step.service, step.version, step.environment];
    return this.requiresServer() ? [...steps, step.server] : steps;
  });

  protected readonly requiresServer = computed(
    () => this.selectedService()?.capabilities?.requiresServer ?? true,
  );
  private readonly nav = stepNav(computed(() => this.steps().length));
  protected readonly stepIndex = this.nav.index;

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly choices = loaded<{
    services: ServiceResponse[];
    environments: EnvironmentResponse[];
    deployments: DeploymentResponse[];
    serverTypes: ServerTypeResponse[];
  }>(
    forkJoin({
      services: this.servicesService
        .listServices(0, WHOLE_LIST_PAGE_SIZE)
        .pipe(map((page) => page.items)),
      environments: this.environmentsService.listEnvironments(),
      deployments: this.deploymentService
        .listDeployments(0, WHOLE_LIST_PAGE_SIZE, true)
        .pipe(map((page) => page.items)),
      serverTypes: this.serversService.listServerTypes(),
    }),
    { services: [], environments: [], deployments: [], serverTypes: [] },
  );

  protected readonly loading = this.choices.loading;
  protected readonly loadError = this.choices.error;
  protected readonly services = computed(() => this.choices.value().services);
  protected readonly environments = computed(() => this.choices.value().environments);
  protected readonly serverTypes = computed(() => this.choices.value().serverTypes);

  protected readonly activeDeployment = computed(
    () =>
      this.choices
        .value()
        .deployments.find(
          (deployment) =>
            deployment.service.id === this.selectedService()?.id &&
            deployment.environment.id === this.selectedEnvironment()?.id,
        ) ?? null,
  );

  protected readonly selectedService = signal<ServiceResponse | null>(null);
  protected readonly selectedEnvironment = signal<EnvironmentResponse | null>(null);
  protected readonly selectedServerType = signal<ServerTypeOption | null>(null);

  protected readonly versions = signal<ServiceVersionResponse[]>([]);
  protected readonly versionsLoading = signal(false);
  protected readonly versionsError = signal(false);
  protected readonly selectedVersion = signal<number | null>(null);

  protected readonly stepValid = computed(() => {
    switch (this.stepIndex()) {
      case 0:
        return this.selectedService() !== null;
      case 1:
        return this.versions().length === 0 || this.selectedVersion() !== null;
      case 2:
        return this.selectedEnvironment() !== null;
      case 3:
        return this.activeDeployment() !== null || this.selectedServerType() !== null;
      default:
        return false;
    }
  });

  private readonly attemptedStep = signal<number | null>(null);

  protected readonly showMissing = computed(
    () => this.attemptedStep() === this.stepIndex() && !this.stepValid(),
  );

  protected readonly missingText = computed(() => {
    const required = this.t().deployments.wizard.required;
    switch (this.stepIndex()) {
      case 0:
        return required.service;
      case 1:
        return required.version;
      case 2:
        return required.environment;
      default:
        return required.serverType;
    }
  });

  protected readonly isFirst = this.nav.isFirst;
  protected readonly isLast = this.nav.isLast;

  protected selectService(service: ServiceResponse): void {
    if (this.selectedService()?.id === service.id) {
      return;
    }
    this.selectedService.set(service);
    this.versions.set([]);
    this.selectedVersion.set(null);
    this.versionsLoading.set(true);
    this.versionsError.set(false);
    const current = () => this.selectedService()?.id === service.id;
    this.servicesService.listServiceVersions(service.id, 0, WHOLE_LIST_PAGE_SIZE).subscribe({
      next: ({ items: versions }) => {
        if (!current()) {
          return;
        }
        this.versions.set(versions);
        this.selectedVersion.set(newestVersion(versions));
        this.versionsLoading.set(false);
      },
      error: () => {
        if (!current()) {
          return;
        }
        this.versions.set([]);
        this.selectedVersion.set(null);
        this.versionsError.set(true);
        this.versionsLoading.set(false);
      },
    });
  }

  protected selectVersion(version: number): void {
    this.selectedVersion.set(version);
  }

  protected selectEnvironment(environment: EnvironmentResponse): void {
    this.selectedEnvironment.set(environment);
  }

  protected selectServerType(serverType: ServerTypeOption | null): void {
    this.selectedServerType.set(serverType);
  }

  protected goTo(index: number): void {
    if (index <= this.stepIndex()) {
      this.stepIndex.set(index);
    }
  }

  protected next(): void {
    if (!this.stepValid()) {
      this.attemptedStep.set(this.stepIndex());
      return;
    }
    this.nav.next();
  }

  protected previous(): void {
    this.nav.previous();
  }

  protected submit(): void {
    if (!this.stepValid()) {
      this.attemptedStep.set(this.stepIndex());
      return;
    }
    const service = this.selectedService();
    const environment = this.selectedEnvironment();
    if (!service || !environment || this.submitting()) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.deploymentService
      .createDeployment({
        service: service.id,
        environment: environment.id,
        version: this.selectedVersion() ?? undefined,
        serverType:
          this.requiresServer() && !this.activeDeployment()
            ? this.selectedServerType()?.id
            : undefined,
      })
      .subscribe({
        next: (deployment) => this.router.navigate(['/deployments', deployment.id]),
        error: (error: HttpErrorResponse) => {
          this.errors.set(toErrorMessages(error, this.t().deployments.wizard.failed));
          this.submitting.set(false);
        },
      });
  }
}
