import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentResponse, DeploymentsControllerService } from '../../api';
import { DeploymentLogs } from '../../deployments/deployment-logs/deployment-logs';
import { Translations } from '../../i18n';

/** One environment the service runs in, and the deployment whose log that is. */
interface EnvironmentChoice {
  deploymentId: string;
  environmentId: string;
  environmentName: string;
}

/**
 * The "Logs" tab a service type's view hosts: what the service writes, read from the deployment
 * it currently runs as. A log belongs to the rollout that wrote it, so this is the same log the
 * deployment's own page shows - reached here because "what is my service saying" is a question
 * about the service, not about a rollout the reader never named.
 *
 * A service can run in more than one environment at once, and those are different machines
 * writing different logs. The environment is therefore picked here, and named even when there is
 * only one: a log with no environment on it is a log the reader has to guess the origin of.
 *
 * A service that was never deployed has no machine and therefore no log, which is a sentence
 * rather than an empty table.
 */
@Component({
  selector: 'blcks-service-logs',
  imports: [DeploymentLogs],
  templateUrl: './service-logs.html',
})
export class ServiceLogs {
  protected readonly t = inject(Translations).messages;

  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The environments this service runs in, by name; empty when it runs nowhere. */
  protected readonly choices = signal<EnvironmentChoice[]>([]);
  /** Set once the deployments answered either way, so the empty state waits for it. */
  protected readonly loaded = signal(false);

  private readonly selectedEnvironment = signal<string | null>(null);

  protected readonly selected = computed(
    () =>
      this.choices().find((choice) => choice.environmentId === this.selectedEnvironment()) ?? null,
  );

  constructor() {
    this.deploymentsService.listDeployments().subscribe({
      next: (deployments) => {
        const choices = this.environmentsOf(deployments);
        this.choices.set(choices);
        this.selectedEnvironment.set(choices[0]?.environmentId ?? null);
        this.loaded.set(true);
      },
      error: () => this.loaded.set(true),
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
  }

  /**
   * What this service runs right now, one deployment per environment. A superseded deployment is
   * history - its machine is gone and its log with it - so what is offered is the active one,
   * which is the same deployment the service's own page reports.
   */
  private environmentsOf(deployments: DeploymentResponse[]): EnvironmentChoice[] {
    return deployments
      .filter((deployment) => deployment.service.id === this.id && !deployment.supersededBy)
      .map((deployment) => ({
        deploymentId: deployment.id,
        environmentId: deployment.environment.id,
        environmentName: deployment.environment.name,
      }))
      .sort((a, b) => a.environmentName.localeCompare(b.environmentName));
  }
}
