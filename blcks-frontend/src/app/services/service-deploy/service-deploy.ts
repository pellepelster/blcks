import { Component, computed, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { catchError, concatMap, forkJoin, from, map, of } from 'rxjs';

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
import { formatMemory } from '../../shared';

/** What deploying the service would do in one environment. */
export type DeployAction = 'up-to-date' | 'redeploy' | 'first';

/** How one environment's deployment ended, once the reader confirmed the plan. */
export type DeployOutcome = 'pending' | 'deployed' | 'failed';

/** One environment as the plan states it, and afterwards as it turned out. */
export interface DeployRow {
  environmentId: string;
  environmentName: string;
  /** The version running there, or null while the service has never run in it. */
  runningVersion: number | null;
  action: DeployAction;
  outcome: DeployOutcome;
  errors: ErrorMessageResponse[];
}

/**
 * The "Deploy…" action of a service view, one button of the view's action bar (FRONTEND.md,
 * "A view's actions sit in one button bar"): it deploys the service's current configuration
 * version into every environment at once, so a service that runs in three of them is not three
 * walks through the deployment wizard answering the same two questions.
 *
 * The ellipsis is meant: the click states the plan and deploys nothing. What each environment
 * would get differs - one already runs the version and must be left alone, one runs an older
 * one, one has never seen the service at all - and that difference is what the reader is
 * confirming.
 *
 * The three cases mirror what the backend allows on create: redeploying the
 * running version is refused, so it is skipped here; the server is chosen once, on the first
 * deployment of a service/environment pair, so a server type is asked for exactly when the plan
 * contains such a first deployment and never sent otherwise.
 */
@Component({
  selector: 'blcks-service-deploy',
  imports: [RouterLink],
  templateUrl: './service-deploy.html',
  // A nested `btn-group`: the view puts this element into its action bar, and bootstrap joins
  // the borders of a nested group with its neighbours. The dialog is `position: fixed` and
  // leaves the group's flex box.
  host: { class: 'btn-group' },
})
export class ServiceDeploy {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly serviceId = input.required<string>();
  readonly serviceName = input.required<string>();
  /** The service's current configuration version - what every environment is brought to. */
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

  protected readonly open = signal(false);
  protected readonly loading = signal(false);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  /** Set once every environment of the plan has been tried; the dialog then reads as a result. */
  protected readonly finished = signal(false);

  protected readonly rows = signal<DeployRow[]>([]);
  protected readonly serverTypes = signal<ServerTypeResponse[]>([]);
  protected readonly serverType = signal<string | null>(null);

  /** The environments that would actually be sent; an up-to-date one is not one of them. */
  protected readonly sendable = computed(() =>
    this.rows().filter((row) => row.action !== 'up-to-date'),
  );

  /**
   * A first deployment brings the server, so the plan needs a type as soon as it holds one - but
   * only for a type that runs on one at all.
   */
  protected readonly needsServerType = computed(
    () => this.requiresServer() && this.rows().some((row) => row.action === 'first'),
  );

  protected readonly canSubmit = computed(
    () =>
      this.sendable().length > 0 &&
      (!this.needsServerType() || this.serverType() !== null) &&
      !this.submitting(),
  );

  protected readonly title = computed(() =>
    this.translations.format(this.t().services.deploy.title, { service: this.serviceName() }),
  );

  protected readonly submitLabel = computed(() =>
    this.translations.plural(this.t().services.deploy.submit, this.sendable().length),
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

  protected openDialog(): void {
    this.open.set(true);
    this.loading.set(true);
    this.loadError.set(false);
    this.finished.set(false);
    this.rows.set([]);
    this.serverType.set(null);

    // Read on open rather than with the page: every reader of a service view would otherwise
    // pay three requests for a button most of them never press.
    forkJoin({
      environments: this.environments.listEnvironments(),
      deployments: this.deployments.listDeployments(),
      serverTypes: this.servers.listServerTypes(),
    }).subscribe({
      next: ({ environments, deployments, serverTypes }) => {
        this.rows.set(this.plan(environments, deployments));
        this.serverTypes.set(serverTypes);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  protected close(): void {
    if (this.submitting()) {
      return;
    }
    this.open.set(false);
  }

  protected selectServerType(id: string): void {
    this.serverType.set(id || null);
  }

  protected submit(): void {
    if (!this.canSubmit()) {
      return;
    }
    const serverType = this.serverType() ?? undefined;

    this.submitting.set(true);

    // One environment at a time: a create supersedes a deployment, drains its jobs and may
    // provision a server, and going in order is what lets every environment report its own
    // outcome instead of one refusal abandoning the rest.
    from(this.sendable())
      .pipe(
        concatMap((row) =>
          this.deployments
            .createDeployment({
              service: this.serviceId(),
              environment: row.environmentId,
              version: this.version(),
              // The server is inherited by every deployment after the first of the pair, and a
              // type that runs on shared infrastructure takes none at all - sending one anyway is
              // refused either way.
              serverType: this.needsServerType() && row.action === 'first' ? serverType : undefined,
            })
            .pipe(
              map(() => ({ row, errors: [] as ErrorMessageResponse[] })),
              catchError((error: HttpErrorResponse) =>
                of({
                  row,
                  errors: toErrorMessages(error, this.t().services.deploy.failed),
                }),
              ),
            ),
        ),
      )
      .subscribe({
        next: ({ row, errors }) => this.settle(row.environmentId, errors),
        complete: () => {
          this.submitting.set(false);
          this.finished.set(true);
        },
      });
  }

  private settle(environmentId: string, errors: ErrorMessageResponse[]): void {
    this.rows.update((rows) =>
      rows.map((row) =>
        row.environmentId === environmentId
          ? { ...row, outcome: errors.length ? 'failed' : 'deployed', errors }
          : row,
      ),
    );
  }

  private plan(
    environments: EnvironmentResponse[],
    deployments: DeploymentResponse[],
  ): DeployRow[] {
    return environments
      .map((environment) => {
        // The same filter the log and metric tabs use: a superseded deployment is history.
        const active = deployments.find(
          (deployment) =>
            !deployment.supersededBy &&
            deployment.service.id === this.serviceId() &&
            deployment.environment.id === environment.id,
        );
        const runningVersion = active?.version ?? null;
        return {
          environmentId: environment.id,
          environmentName: environment.name,
          runningVersion,
          action: this.action(runningVersion),
          outcome: 'pending' as const,
          errors: [],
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
