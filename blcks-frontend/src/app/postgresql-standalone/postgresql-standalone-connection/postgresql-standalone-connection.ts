import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  PostgresqlConnectionResponse,
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment } from '../../services/service-environments';
import { CopyButton } from '../../shared';

/**
 * "Connection" tab: what a client needs to reach the instance. The port, the superuser and its
 * password belong to the service and are the same wherever it runs; the host is the machine of one
 * environment, so the environment is picked here the way the log and metrics tabs pick it.
 *
 * The host is empty until there is a machine, which is why the connection url is only shown once
 * there is one - a url with no host in it connects to nothing.
 */
@Component({
  selector: 'blcks-postgresql-standalone-connection',
  imports: [CopyButton, EnvironmentPicker],
  templateUrl: './postgresql-standalone-connection.html',
})
export class PostgresqlStandaloneConnection {
  protected readonly t = inject(Translations).messages;

  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly service = signal<PostgresqlStandaloneResponse | null>(null);
  protected readonly loadError = signal(false);

  private readonly selectedEnvironment = signal<string | null>(null);

  /** The environments the instance runs in, as the shared picker takes them. */
  protected readonly choices = computed<ServiceEnvironment[]>(() =>
    (this.service()?.connections ?? []).map((connection) => ({
      deploymentId: connection.deployment,
      environmentId: connection.environmentId,
      environmentName: connection.environmentName,
    })),
  );

  protected readonly selected = computed<PostgresqlConnectionResponse | null>(
    () =>
      this.service()?.connections?.find(
        (connection) => connection.environmentId === this.selectedEnvironment(),
      ) ?? null,
  );

  /** Empty values render as `-`, the way they do everywhere else in the console. */
  protected readonly host = computed(() => this.selected()?.host ?? '-');

  /**
   * The instance as one connection string, which is what a client is usually configured with.
   * Null until the chosen environment has a machine to name.
   */
  protected readonly url = computed(() => {
    const service = this.service();
    const host = this.selected()?.host;
    if (!service || !host) {
      return null;
    }
    return `postgresql://${service.superuser}:${service.password}@${host}:${service.port}/postgres`;
  });

  constructor() {
    this.postgresqlService.getPostgresqlStandaloneService(this.id).subscribe({
      next: (service) => {
        this.service.set(service);
        this.selectedEnvironment.set(service.connections[0]?.environmentId ?? null);
      },
      error: () => this.loadError.set(true),
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
  }
}
