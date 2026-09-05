import { Component, ElementRef, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { forkJoin } from 'rxjs';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  EnvironmentResponse,
  EnvironmentsControllerService,
  ErrorMessageResponse,
  ServicesControllerService,
} from '../../api';
import { toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { MenuKeyboard, Modal } from '../../shared';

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
 * The environment is asked for by the button itself, because the secrets are per environment: a
 * service holds its own set in each environment it runs in, and rotating production must not touch
 * staging. An environment the service has never run in is shown and withdrawn, with the reason -
 * hiding it would leave the reader looking for it.
 *
 * The ellipsis is meant: choosing an environment says what rotating would do and rotates nothing
 * until the reader confirms it. What is being confirmed is that the credentials the tenant's own
 * clients hold stop being the current ones.
 *
 * Rotating rolls nothing out. A deployment keeps the secrets it was deployed with (ADR 0005), so
 * the service goes on running and answering as before, and the version the rotation writes is what
 * has to be deployed to put the new secrets in place. The dialog says so, because a reader who
 * stops after this button would otherwise believe the rotation is complete.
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
export class ServiceRotateSecrets {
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
  private readonly deployments = inject(DeploymentsControllerService);
  private readonly environments = inject(EnvironmentsControllerService);

  protected readonly menuOpen = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  /** Set once the rotation was accepted; the dialog then reads as a result. */
  protected readonly finished = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly choices = signal<RotateChoice[]>([]);
  /** The environment being confirmed; null while no dialog is open. */
  protected readonly chosen = signal<RotateChoice | null>(null);
  /** The version the rotation wrote, once it ran. */
  protected readonly version = signal<number | null>(null);

  /**
   * The button group this component is, holding the toggle and the menu it opens. A click inside
   * it is the menu's own business - the toggle included, which would otherwise close the menu in
   * the same click that opened it.
   */
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly publishesDirectly = computed(() => this.serviceType() === PAGES);

  protected readonly canSubmit = computed(() => this.chosen() !== null && !this.submitting());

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

  protected toggleMenu(): void {
    if (this.menuOpen()) {
      this.closeMenu();
      return;
    }
    this.menuOpen.set(true);
    this.read();
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }

  /** A click outside the button group closes the menu. */
  protected onDocumentClick(event: Event): void {
    if (this.menuOpen() && !this.host.nativeElement.contains(event.target as Node)) {
      this.closeMenu();
    }
  }

  /** What the entry says about the environment: the version it runs, or that it runs nothing. */
  protected hint(choice: RotateChoice): string {
    const messages = this.t().services.rotateSecrets;
    if (!choice.hasSecrets) {
      return messages.neverDeployed;
    }
    return choice.runningVersion === null ? messages.notRunning : `v${choice.runningVersion}`;
  }

  /**
   * Choosing an environment opens the confirmation rather than rotating: what the rotation costs
   * differs by environment - production's credentials are not staging's - and that is what the
   * reader is confirming.
   */
  protected choose(choice: RotateChoice): void {
    this.closeMenu();
    this.errors.set([]);
    this.finished.set(false);
    this.version.set(null);
    this.chosen.set(choice);
  }

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.chosen.set(null);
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
   * The environments the tenant has, each with whether the service holds secrets there. Read when
   * the menu opens rather than with the page: every reader of a service view would otherwise pay
   * two requests for a button most of them never press.
   */
  private read(): void {
    this.loading.set(true);
    this.loadError.set(false);

    forkJoin({
      environments: this.environments.listEnvironments(),
      deployments: this.deployments.listDeployments(),
    }).subscribe({
      next: ({ environments, deployments }) => {
        this.choices.set(this.plan(environments, deployments));
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  private plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): RotateChoice[] {
    return environments
      .map((environment) => {
        const own = deployments.filter(
          (deployment) =>
            deployment.service.id === this.serviceId() &&
            deployment.environment.id === environment.id,
        );
        // Any deployment at all, superseded and deleted ones included: the pair the secrets hang
        // off is made by the first deployment and outlives every one of them, so a service that
        // was taken down still holds its secrets here.
        const active = own.find((deployment) => !deployment.supersededBy && !deployment.deleted);
        return {
          environmentId: environment.id,
          environmentName: environment.name,
          runningVersion: active?.version ?? null,
          hasSecrets: own.length > 0,
        };
      })
      .sort((a, b) => a.environmentName.localeCompare(b.environmentName));
  }
}
