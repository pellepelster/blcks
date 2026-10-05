import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { DeploymentResponse, EnvironmentResponse, ServicesControllerService } from '../../api';
import { toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { MenuKeyboard, Modal } from '../../shared';
import { EnvironmentActionMenu } from '../environment-action-menu';
import { isActiveDeployment } from '../service-environments';

const PAGES = 'pages';

export interface RotateChoice {
  environmentId: string;
  environmentName: string;
  runningVersion: number | null;
  hasSecrets: boolean;
}

@Component({
  selector: 'blcks-service-rotate-secrets',
  imports: [MenuKeyboard, Modal],
  templateUrl: './service-rotate-secrets.html',
  host: {
    class: 'btn-group',
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'closeMenu()',
  },
})
export class ServiceRotateSecrets extends EnvironmentActionMenu<RotateChoice> {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly serviceId = input.required<string>();
  readonly serviceName = input.required<string>();
  readonly serviceType = input.required<string>();

  private readonly services = inject(ServicesControllerService);

  protected readonly version = signal<number | null>(null);

  protected readonly publishesDirectly = computed(() => this.serviceType() === PAGES);

  protected readonly title = computed(() =>
    this.translations.format(this.t().services.rotateSecrets.title, {
      service: this.serviceName(),
      environment: this.chosen()?.environmentName ?? '',
    }),
  );

  protected readonly doneText = computed(() =>
    this.translations.format(this.t().services.rotateSecrets.rotated, {
      version: this.version() ?? '',
      environment: this.chosen()?.environmentName ?? '',
    }),
  );

  protected hint(choice: RotateChoice): string {
    const messages = this.t().services.rotateSecrets;
    if (!choice.hasSecrets) {
      return messages.neverDeployed;
    }
    return choice.runningVersion === null ? messages.notRunning : `v${choice.runningVersion}`;
  }

  protected override choose(choice: RotateChoice): void {
    this.version.set(null);
    super.choose(choice);
  }

  protected submit(): void {
    const choice = this.chosen();
    if (!this.canSubmit() || choice === null) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.services.rotateServiceSecrets(this.serviceId(), choice.environmentId).subscribe({
      next: (rotation) => {
        this.submitting.set(false);
        this.version.set(rotation.version);
        this.finished.set(true);
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.errors.set(toErrorMessages(error, this.t().services.rotateSecrets.failed));
      },
    });
  }

  protected override readonly activeDeploymentsOnly = false;

  protected plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): RotateChoice[] {
    return environments.map((environment) => {
      const own = deployments.filter((deployment) => deployment.environment.id === environment.id);
      const active = own.find(isActiveDeployment);
      return {
        environmentId: environment.id,
        environmentName: environment.name,
        runningVersion: active?.version ?? null,
        hasSecrets: own.length > 0,
      };
    });
  }

  protected nameOf(choice: RotateChoice): string {
    return choice.environmentName;
  }
}
