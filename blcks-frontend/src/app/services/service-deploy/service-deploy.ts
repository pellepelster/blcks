import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  EnvironmentResponse,
  ServersControllerService,
  ServerTypeResponse,
} from '../../api';
import { toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { MenuKeyboard, Modal, ServerTypePicker, type ServerTypeOption } from '../../shared';
import { EnvironmentActionMenu } from '../environment-action-menu';

export type DeployAction = 'up-to-date' | 'redeploy' | 'first' | 'deleting';

export interface DeployChoice {
  environmentId: string;
  environmentName: string;
  runningVersion: number | null;
  action: DeployAction;
}

export function isWithdrawn(choice: DeployChoice): boolean {
  return choice.action === 'up-to-date' || choice.action === 'deleting';
}

@Component({
  selector: 'blcks-service-deploy',
  imports: [RouterLink, MenuKeyboard, Modal, ServerTypePicker],
  templateUrl: './service-deploy.html',
  host: {
    class: 'btn-group',
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'closeMenu()',
  },
})
export class ServiceDeploy extends EnvironmentActionMenu<DeployChoice> {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly serviceId = input.required<string>();
  readonly serviceName = input.required<string>();
  readonly version = input.required<number>();

  readonly requiresServer = input.required<boolean>();

  private readonly deployments = inject(DeploymentsControllerService);
  private readonly servers = inject(ServersControllerService);

  protected readonly serverTypes = signal<ServerTypeResponse[]>([]);
  protected readonly serverType = signal<string | null>(null);

  protected readonly needsServerType = computed(
    () => this.requiresServer() && this.chosen()?.action === 'first',
  );

  protected override readonly canSubmit = computed(
    () =>
      this.chosen() !== null &&
      (!this.needsServerType() || this.serverType() !== null) &&
      !this.submitting(),
  );

  protected readonly title = computed(() =>
    this.translations.format(this.t().services.deploy.title, {
      service: this.serviceName(),
      environment: this.chosen()?.environmentName ?? '',
    }),
  );

  protected readonly intro = computed(() =>
    this.translations.format(this.t().services.deploy.intro, { version: this.version() }),
  );

  protected readonly submitLabel = computed(() =>
    this.translations.format(this.t().services.deploy.submit, { version: this.version() }),
  );

  protected readonly doneText = computed(() =>
    this.translations.format(this.t().services.deploy.deployed, {
      version: this.version(),
      environment: this.chosen()?.environmentName ?? '',
    }),
  );

  protected readonly isWithdrawn = isWithdrawn;

  protected hint(choice: DeployChoice): string {
    const messages = this.t().services.deploy;
    switch (choice.action) {
      case 'up-to-date':
        return `v${choice.runningVersion} · ${messages.upToDate}`;
      case 'deleting':
        return `v${choice.runningVersion} · ${messages.deleting}`;
      case 'redeploy':
        return `v${choice.runningVersion} → v${this.version()}`;
      default:
        return `${messages.first} · v${this.version()}`;
    }
  }

  protected override choose(choice: DeployChoice): void {
    this.serverType.set(null);
    super.choose(choice);

    if (this.needsServerType() && this.serverTypes().length === 0) {
      this.servers.listServerTypes().subscribe({
        next: (serverTypes) => this.serverTypes.set(serverTypes),
        error: () =>
          this.errors.set([
            { code: 'SERVER_TYPES', field: '', message: this.t().services.deploy.serverTypesError },
          ]),
      });
    }
  }

  protected selectServerType(serverType: ServerTypeOption | null): void {
    this.serverType.set(serverType?.id ?? null);
  }

  protected submit(): void {
    const choice = this.chosen();
    if (!this.canSubmit() || choice === null) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.deployments
      .createDeployment({
        service: this.serviceId(),
        environment: choice.environmentId,
        version: this.version(),
        serverType: this.needsServerType() ? (this.serverType() ?? undefined) : undefined,
      })
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.finished.set(true);
        },
        error: (error: HttpErrorResponse) => {
          this.submitting.set(false);
          this.errors.set(toErrorMessages(error, this.t().services.deploy.failed));
        },
      });
  }

  protected plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): DeployChoice[] {
    return environments.map((environment) => {
      const active = deployments.find((deployment) => deployment.environment.id === environment.id);
      return {
        environmentId: environment.id,
        environmentName: environment.name,
        runningVersion: active?.version ?? null,
        action: this.action(active),
      };
    });
  }

  protected nameOf(choice: DeployChoice): string {
    return choice.environmentName;
  }

  private action(active: DeploymentResponse | undefined): DeployAction {
    if (active === undefined) {
      return 'first';
    }
    if (active.deletionRequested) {
      return 'deleting';
    }
    return active.version === this.version() ? 'up-to-date' : 'redeploy';
  }
}
