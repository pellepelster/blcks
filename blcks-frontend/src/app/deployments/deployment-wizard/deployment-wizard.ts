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

  /**
   * The server step exists only for a type that runs on a server of its own; a service that
   * serves through shared infrastructure is deployed with no server at all, so it is not a
   * question to ask. The service is picked in the first step, so the list shortens as soon as
   * there is an answer.
   */
  protected readonly steps = computed(() => {
    const step = this.t().common.column;
    const steps = [step.service, step.version, step.environment];
    return this.requiresServer() ? [...steps, step.server] : steps;
  });

  /** True until a service is picked: the wizard offers the step it would otherwise take away. */
  protected readonly requiresServer = computed(
    () => this.selectedService()?.capabilities?.requiresServer ?? true,
  );
  private readonly nav = stepNav(computed(() => this.steps().length));
  protected readonly stepIndex = this.nav.index;

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  /** The four sources are independent, so they load in one parallel request. */
  private readonly choices = loaded<{
    services: ServiceResponse[];
    environments: EnvironmentResponse[];
    deployments: DeploymentResponse[];
    serverTypes: ServerTypeResponse[];
  }>(
    forkJoin({
      // The wizard picks out of the whole list rather than paging it, so it asks for the largest
      // page the backend serves. A tenant past that many services picks out of the first page.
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

  /**
   * The active deployment of the chosen service/environment pair. When it exists the
   * service stays on that deployment's server, so the server step is display-only;
   * the server type chooser appears only on the first deployment of the pair.
   *
   * Every deployment read here is already an active one, because the read asks for those alone.
   */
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
  /** The history could not be read - not the same as a service with no stored version. */
  protected readonly versionsError = signal(false);
  // null means "let the server pin the latest configuration version" (only relevant
  // while versions are loading; the newest stored version is preselected below).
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
        // only reached while the type has a server step at all
        return this.activeDeployment() !== null || this.selectedServerType() !== null;
      default:
        return false;
    }
  });

  /**
   * The step the reader tried to leave, with Continue or Create, before it was complete. The
   * buttons stay enabled and say what is missing instead (FRONTEND.md, "a step says what is
   * missing"); the line goes once the choice is made or another step is open.
   */
  private readonly attemptedStep = signal<number | null>(null);

  protected readonly showMissing = computed(
    () => this.attemptedStep() === this.stepIndex() && !this.stepValid(),
  );

  /** What the open step still needs, in the words of the step. */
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
    // a slow answer for a service the user has moved on from must not land on the new one
    const current = () => this.selectedService()?.id === service.id;
    // The newest versions alone: the picker offers what a reader would roll out, and the newest
    // is the default. An older one is reached from the service's own version history.
    this.servicesService.listServiceVersions(service.id, 0, WHOLE_LIST_PAGE_SIZE).subscribe({
      next: ({ items: versions }) => {
        if (!current()) {
          return;
        }
        this.versions.set(versions);
        // Default to the newest stored version (the current configuration).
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
        // Only the first deployment of a service/environment pair brings a server;
        // afterwards the backend inherits the superseded deployment's server.
        // A type that runs on shared infrastructure takes none, and after the first deployment
        // of a pair the server is inherited; sending one anyway is refused either way.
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
