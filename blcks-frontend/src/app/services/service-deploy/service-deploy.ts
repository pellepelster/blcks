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
import { formatMemory, MenuKeyboard, Modal } from '../../shared';
import { EnvironmentActionMenu } from '../environment-action-menu';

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
 * The "Deploy…" action of a service view, one button of the view's action bar (FRONTEND.md, "A
 * view's actions sit in one button bar"). Its menu names the tenant's environments, and choosing
 * one deploys the service's current configuration version there.
 *
 * The three cases mirror what the backend allows: redeploying the running version is refused, so an
 * environment already on it is offered and withdrawn, and a server type is asked for on the first
 * deployment of a pair alone. {@link EnvironmentActionMenu} owns the menu, the read and the dialog.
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
export class ServiceDeploy extends EnvironmentActionMenu<DeployChoice> {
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
  private readonly servers = inject(ServersControllerService);

  protected readonly serverTypes = signal<ServerTypeResponse[]>([]);
  protected readonly serverType = signal<string | null>(null);

  /**
   * A first deployment brings the server, so it is asked for as soon as the chosen environment
   * has never run the service - but only for a type that runs on a machine at all.
   */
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

  /**
   * The offered types under the provider they come from. A type's name only says what it is
   * within its provider - two providers both have a "small" - so the provider is what makes the
   * list readable once there is more than one. The group is labelled with the provider name and,
   * where the provider has one, its description - the words a tenant knows the provider by.
   */
  protected readonly serverTypeGroups = computed(() => {
    const groups = new Map<string, { label: string; types: ServerTypeResponse[] }>();
    for (const serverType of this.serverTypes()) {
      const group = groups.get(serverType.providerName);
      if (group) {
        group.types.push(serverType);
      } else {
        const { providerName, providerDescription } = serverType;
        groups.set(providerName, {
          label: providerDescription ? `${providerName} - ${providerDescription}` : providerName,
          types: [serverType],
        });
      }
    }
    return [...groups.entries()]
      .map(([provider, group]) => ({ provider, ...group }))
      .sort((a, b) => a.provider.localeCompare(b.provider));
  });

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
   * A first deployment brings a machine, so its types are read now - and only now, for the
   * readers who get here.
   */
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

  protected plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): DeployChoice[] {
    return environments.map((environment) => {
      // The read asks for this service's active rollouts alone, so the environment is all that
      // is left to match on.
      const active = deployments.find(
        (deployment) => deployment.environment.id === environment.id,
      );
      const runningVersion = active?.version ?? null;
      return {
        environmentId: environment.id,
        environmentName: environment.name,
        runningVersion,
        action: this.action(runningVersion),
      };
    });
  }

  protected nameOf(choice: DeployChoice): string {
    return choice.environmentName;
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
