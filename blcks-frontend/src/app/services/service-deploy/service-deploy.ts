import { Component, ElementRef, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';

import {
  DeploymentResponse,
  DeploymentsControllerService,
  EnvironmentResponse,
  EnvironmentsControllerService,
  ErrorMessageResponse,
  ServersControllerService,
  ServerTypeResponse,
} from '../../api';
import { toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { formatMemory, MenuKeyboard, Modal } from '../../shared';

/** What deploying the service would do in one environment. */
export type DeployAction = 'up-to-date' | 'redeploy' | 'first';

/** One environment the button offers, and what deploying into it would mean. */
export interface DeployChoice {
  environmentId: string;
  environmentName: string;
  /** The version running there, or null while the service has never run in it. */
  runningVersion: number | null;
  action: DeployAction;
}

/**
 * The "Deploy…" action of a service view, one button of the view's action bar (FRONTEND.md,
 * "A view's actions sit in one button bar"): its menu names the environments the tenant has, and
 * choosing one is what starts a deployment of the service's current configuration version there.
 *
 * The environment is asked for by the button itself rather than by a control beside it: a
 * deployment is always into one environment, and a separate picker reads as unrelated to the
 * action it governs.
 *
 * The ellipsis is meant: choosing an environment states what would happen and deploys nothing
 * until the reader confirms it. What the confirmation says differs by environment - one runs an
 * older version, one has never seen the service at all - and that difference is what is being
 * confirmed.
 *
 * The three cases mirror what the backend allows on create: redeploying the running version is
 * refused, so an environment already on it is offered but withdrawn; the server is chosen once,
 * on the first deployment of a service/environment pair, so a server type is asked for exactly
 * then and never sent otherwise.
 */
@Component({
  selector: 'blcks-service-deploy',
  imports: [RouterLink, MenuKeyboard, Modal],
  templateUrl: './service-deploy.html',
  // A nested `btn-group`: the view puts this element into its action bar, and bootstrap joins
  // the borders of a nested group with its neighbours. The dialog is `position: fixed` and
  // leaves the group's flex box.
  host: {
    class: 'btn-group',
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'closeMenu()',
  },
})
export class ServiceDeploy {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly serviceId = input.required<string>();
  readonly serviceName = input.required<string>();
  /** The service's current configuration version - what the chosen environment is brought to. */
  readonly version = input.required<number>();

  /**
   * Whether a deployment of this type runs on a server of its own, as the service's capabilities
   * report it. A type that serves through shared infrastructure is deployed with no server type
   * at all, so the dialog asks for none.
   */
  readonly requiresServer = input.required<boolean>();

  private readonly deployments = inject(DeploymentsControllerService);
  private readonly environments = inject(EnvironmentsControllerService);
  private readonly servers = inject(ServersControllerService);

  protected readonly menuOpen = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  /** Set once the deployment was accepted; the dialog then reads as a result. */
  protected readonly finished = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly choices = signal<DeployChoice[]>([]);
  /** The environment being confirmed; null while no dialog is open. */
  protected readonly chosen = signal<DeployChoice | null>(null);
  protected readonly serverTypes = signal<ServerTypeResponse[]>([]);
  protected readonly serverType = signal<string | null>(null);

  /**
   * The button group this component is, holding the toggle and the menu it opens. A click
   * inside it is the menu's own business - the toggle included, which would otherwise close
   * the menu in the same click that opened it.
   */
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /**
   * A first deployment brings the server, so it is asked for as soon as the chosen environment
   * has never run the service - but only for a type that runs on a machine at all.
   */
  protected readonly needsServerType = computed(
    () => this.requiresServer() && this.chosen()?.action === 'first',
  );

  protected readonly canSubmit = computed(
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

  /**
   * The offered types under the provider they come from. A type's name only says what it is
   * within its provider - two providers both have a "small" - so the provider is what makes the
   * list readable once there is more than one.
   */
  protected readonly serverTypeGroups = computed(() => {
    const groups = new Map<string, ServerTypeResponse[]>();
    for (const serverType of this.serverTypes()) {
      const group = groups.get(serverType.providerName);
      if (group) {
        group.push(serverType);
      } else {
        groups.set(serverType.providerName, [serverType]);
      }
    }
    return [...groups.entries()]
      .map(([provider, types]) => ({ provider, types }))
      .sort((a, b) => a.provider.localeCompare(b.provider));
  });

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

  /**
   * What deploying into that environment would mean, as the menu says it: the version it would
   * be brought from, or that it has never run the service.
   */
  protected hint(choice: DeployChoice): string {
    const messages = this.t().services.deploy;
    switch (choice.action) {
      case 'up-to-date':
        return `v${choice.runningVersion} · ${messages.upToDate}`;
      case 'redeploy':
        return `v${choice.runningVersion} → v${this.version()}`;
      default:
        return `${messages.first} · v${this.version()}`;
    }
  }

  /**
   * Choosing an environment opens the confirmation rather than deploying: what is about to
   * happen differs by environment, and that is what the reader is confirming. A first deployment
   * brings a machine, so its types are read now - and only now, for the readers who get here.
   */
  protected choose(choice: DeployChoice): void {
    this.closeMenu();
    this.errors.set([]);
    this.finished.set(false);
    this.serverType.set(null);
    this.chosen.set(choice);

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

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.chosen.set(null);
  }

  protected selectServerType(id: string): void {
    this.serverType.set(id || null);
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
        // The server is inherited by every deployment after the first of the pair, and a type
        // that runs on shared infrastructure takes none at all - sending one anyway is refused
        // either way.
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

  /**
   * The environments the tenant has, each with what a deployment into it would do. Read when the
   * menu opens rather than with the page: every reader of a service view would otherwise pay two
   * requests for a button most of them never press. Read again on every open, because what runs
   * where changes while the page stays.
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
  ): DeployChoice[] {
    return environments
      .map((environment) => {
        // The same filter the log and metric tabs use: a superseded or deleted deployment is history.
        const active = deployments.find(
          (deployment) =>
            !deployment.supersededBy &&
            !deployment.deleted &&
            deployment.service.id === this.serviceId() &&
            deployment.environment.id === environment.id,
        );
        const runningVersion = active?.version ?? null;
        return {
          environmentId: environment.id,
          environmentName: environment.name,
          runningVersion,
          action: this.action(runningVersion),
        };
      })
      .sort((a, b) => a.environmentName.localeCompare(b.environmentName));
  }

  private action(runningVersion: number | null): DeployAction {
    if (runningVersion === null) {
      return 'first';
    }
    return runningVersion === this.version() ? 'up-to-date' : 'redeploy';
  }

  protected serverTypeLabel(serverType: ServerTypeResponse): string {
    return `${serverType.name} · ${serverType.cpus} vCPU · ${formatMemory(serverType.memory)}`;
  }
}
