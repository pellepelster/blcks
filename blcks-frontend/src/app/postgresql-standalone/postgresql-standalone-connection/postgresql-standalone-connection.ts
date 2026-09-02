import { Component, computed, inject, signal } from '@angular/core';

import { PostgresqlConnectionResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment } from '../../services/service-environments';
import { CopyButton } from '../../shared';
import { PostgresqlStandaloneStore } from '../postgresql-standalone-store';

/**
 * "Connection" tab: what a client needs to reach the instance. The port and the superuser's name
 * are the same wherever it runs; the host and the password belong to one environment's machine and
 * its cluster, so the environment is picked here the way the log and metrics tabs pick it.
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

  /** The instance the view shell already read; this tab asks for nothing of its own. */
  protected readonly store = inject(PostgresqlStandaloneStore);
  protected readonly service = computed(() => this.store.view.value().service);

  /** Null until a choice is made; the first environment the instance runs in until then. */
  private readonly picked = signal<string | null>(null);
  private readonly selectedEnvironment = computed(
    () => this.picked() ?? this.service()?.connections[0]?.environmentId ?? null,
  );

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
      this.service()?.connections.find(
        (connection) => connection.environmentId === this.selectedEnvironment(),
      ) ?? null,
  );

  /** Empty values render as `-`, the way they do everywhere else in the console. */
  protected readonly host = computed(() => this.selected()?.host ?? '-');

  /** The superuser password of the picked environment's cluster; every environment has its own. */
  protected readonly password = computed(() => this.selected()?.password || '-');

  /**
   * The instance as one connection string, which is what a client is usually configured with.
   * Null until the chosen environment has a machine to name.
   */
  protected readonly url = computed(() => {
    const service = this.service();
    const selected = this.selected();
    if (!service || !selected?.host) {
      return null;
    }
    return `postgresql://${service.superuser}:${selected.password}@${selected.host}:${service.port}/postgres`;
  });

  protected onEnvironmentChange(environmentId: string): void {
    this.picked.set(environmentId);
  }
}
