import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';

import { DeploymentResponse, EnvironmentResponse, ServicesControllerService } from '../../api';
import { toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { MenuKeyboard, Modal } from '../../shared';
import { EnvironmentActionMenu } from '../environment-action-menu';
import { isActiveDeployment } from '../service-environments';

/** The service type whose secrets are its publish credentials, not something on a machine. */
const PAGES = 'pages';

/** One environment the button offers, and whether it holds secrets to rotate. */
export interface RotateChoice {
  environmentId: string;
  environmentName: string;
  /** The version running there, or null when nothing runs there now. */
  runningVersion: number | null;
  /**
   * Whether the service has ever run in the environment. Its secrets belong to that pair, and a
   * pair the service was never deployed into holds none, so there is nothing to rotate.
   */
  hasSecrets: boolean;
}

/**
 * The "Rotate secrets…" action of a service view, one button of the view's action bar
 * (FRONTEND.md, "A view's actions sit in one button bar").
 *
 * The button asks for the environment itself, because the secrets are per environment and rotating
 * production must not touch staging. An environment the service never ran in is shown and
 * withdrawn with the reason, because hiding it would leave the reader looking.
 *
 * Rotating deploys nothing: a deployment keeps the secrets it was made with, and the version the
 * rotation writes has to be deployed to put the new ones in place. The dialog says so.
 * {@link EnvironmentActionMenu} owns the menu, the read behind it and the dialog.
 */
@Component({
  selector: 'blcks-service-rotate-secrets',
  imports: [MenuKeyboard, Modal],
  templateUrl: './service-rotate-secrets.html',
  // A nested `btn-group`, so bootstrap joins this button's borders with its neighbours in the
  // view's action bar. The dialog is `position: fixed` and leaves the group's flex box.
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
  /**
   * The service's type. Only used to say what rotating costs: a page's keys publish through the
   * console's own endpoint rather than from a machine, so rotating them stops the old key at once,
   * while every other type's secrets change on the machine with the next deployment.
   */
  readonly serviceType = input.required<string>();

  private readonly services = inject(ServicesControllerService);

  /** The version the rotation wrote, once it ran. */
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

  /** What the entry says about the environment: the version it runs, or that it runs nothing. */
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

  /**
   * The whole history of the service, not just what runs now: an environment keeps its secrets
   * after the service is taken down there, and the menu has to offer a rotation for it.
   */
  protected override readonly activeDeploymentsOnly = false;

  protected plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): RotateChoice[] {
    return environments.map((environment) => {
      // Any deployment at all, superseded and deleted ones included: the pair the secrets hang
      // off is made by the first deployment and outlives every one of them, so a service that
      // was taken down still holds its secrets here. That is why the read does not ask for the
      // active ones alone; see [activeDeploymentsOnly].
      const own = deployments.filter(
        (deployment) => deployment.environment.id === environment.id,
      );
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
