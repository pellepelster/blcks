import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';

import {
  DeploymentsControllerService,
  EnvironmentResponse,
  EnvironmentsControllerService,
  ErrorMessageResponse,
  ServiceResponse,
  ServicesControllerService,
  ServiceVersionResponse,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { LocalDateTimePipe, stepNav, WizardShell } from '../../shared';

const STEPS = ['Service', 'Version', 'Environment'] as const;

@Component({
  selector: 'blcks-deployment-wizard',
  imports: [RouterLink, PageHeader, FormErrors, LocalDateTimePipe, WizardShell],
  templateUrl: './deployment-wizard.html',
})
export class DeploymentWizard {
  protected readonly t = inject(Translations).messages;

  private readonly deploymentService = inject(DeploymentsControllerService);
  private readonly servicesService = inject(ServicesControllerService);
  private readonly environmentsService = inject(EnvironmentsControllerService);
  private readonly router = inject(Router);

  protected readonly steps = computed(() => {
    const step = this.t().deployments.wizard.step;
    return [step.service, step.version, step.environment];
  });
  private readonly nav = stepNav(STEPS.length);
  protected readonly stepIndex = this.nav.index;

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly services = signal<ServiceResponse[]>([]);
  protected readonly environments = signal<EnvironmentResponse[]>([]);

  protected readonly selectedService = signal<ServiceResponse | null>(null);
  protected readonly selectedEnvironment = signal<EnvironmentResponse | null>(null);

  protected readonly versions = signal<ServiceVersionResponse[]>([]);
  protected readonly versionsLoading = signal(false);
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
        this.loadEnvironments();
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  private loadEnvironments(): void {
    this.environmentsService.listEnvironments().subscribe({
      next: (environments) => {
        this.environments.set(environments);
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

  protected selectEnvironment(environment: EnvironmentResponse): void {
    this.selectedEnvironment.set(environment);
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
      })
      .subscribe({
        next: () => this.router.navigate(['/deployments']),
        error: (error: HttpErrorResponse) => {
          this.errors.set(toErrorMessages(error, this.t().deployments.wizard.failed));
          this.submitting.set(false);
        },
      });
  }
}
