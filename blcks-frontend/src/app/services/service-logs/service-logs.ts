import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DeploymentsControllerService } from '../../api';
import { DeploymentLogs } from '../../deployments/deployment-logs/deployment-logs';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../service-environments';

/**
 * The "Logs" tab a service type's view hosts: what the service writes, read from the deployment
 * it currently runs as. A log belongs to the rollout that wrote it, so this is the same log the
 * deployment's own page shows - reached here because "what is my service saying" is a question
 * about the service, not about a rollout the reader never named.
 *
 * A service can run in more than one environment at once, and those are different machines
 * writing different logs, so the environment is picked here.
 *
 * A service that was never deployed has no machine and therefore no log, which is a sentence
 * rather than an empty table.
 */
@Component({
  selector: 'blcks-service-logs',
  imports: [DeploymentLogs, EnvironmentPicker],
  templateUrl: './service-logs.html',
})
export class ServiceLogs {
  protected readonly t = inject(Translations).messages;

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly choices = signal<ServiceEnvironment[]>([]);
  /** Set once the deployments answered either way, so the empty state waits for it. */
  protected readonly loaded = signal(false);

  protected readonly selectedEnvironment = signal<string | null>(null);

  protected readonly selected = computed(
    () =>
      this.choices().find((choice) => choice.environmentId === this.selectedEnvironment()) ?? null,
  );

  constructor() {
    serviceEnvironments(inject(DeploymentsControllerService), this.id).subscribe({
      next: (choices) => {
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
}
