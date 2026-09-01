import { Component, computed, inject, input, signal } from '@angular/core';

import { PostgresqlConnectionResponse, PostgresqlStandaloneResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment } from '../../services/service-environments';
import { CopyButton } from '../../shared';

/**
 * "Connection" tab: what a client needs to reach the instance. The port and the superuser's name
 * are the same wherever it runs; the host and the password belong to one environment's machine and
 * its cluster.
 *
 * The instance is read by whoever hosts this - a service view has it in its store, a deployment
 * view reads it for the rollout it is about - and so is the state of that read, so the tab shows
 * the same three states either way without knowing which of them it is in.
 *
 * [environment] is the one environment this is about, for a host that has already chosen it: a
 * deployment runs in exactly one and its page says which, so there is nothing to pick, the way its
 * log and metrics tabs work. Left null, the reader picks between the environments the instance
 * runs in.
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

  readonly service = input.required<PostgresqlStandaloneResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);
  readonly environment = input<string | null>(null);

  /** A host that named the environment has nothing to pick between; see [environment]. */
  protected readonly picksEnvironment = computed(() => this.environment() === null);

  /** Null until a choice is made; the host's environment, else the first one, until then. */
  private readonly picked = signal<string | null>(null);
  private readonly selectedEnvironment = computed(
    () =>
      this.picked() ?? this.environment() ?? this.service()?.connections[0]?.environmentId ?? null,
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
