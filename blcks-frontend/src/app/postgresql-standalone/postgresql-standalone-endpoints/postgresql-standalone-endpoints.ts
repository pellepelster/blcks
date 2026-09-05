import { Component, computed, inject, input, signal } from '@angular/core';

import {
  PostgresqlEndpointResponse,
  PostgresqlDatabaseCredentialsResponse,
  PostgresqlStandaloneResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment } from '../../services/service-environments';
import { CopyButton, SecretValue } from '../../shared';

/** The database every instance holds, which the superuser connects to. */
const MAINTENANCE_DATABASE = 'postgres';

/** The way of connecting that is about the instance rather than one database it holds. */
const GENERAL = 'general';

/**
 * One way of connecting, rendered as a local sub tab of the endpoints tab: the instance itself,
 * or one database on it. [database] is null for the first.
 */
interface EndpointWay {
  readonly id: string;
  readonly label: string;
  readonly database: PostgresqlDatabaseCredentialsResponse | null;
}

/**
 * "Endpoints" tab: what a client needs to reach the instance. The port and the superuser's name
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
 * Who connects is a local sub tab, in the style the publish tab of a page uses: plain state, not a
 * router child, so the address of the tab stays what it is. "General" holds the superuser, and one
 * sub tab per database holds the admin account blcks created with it - which is the account an
 * application connects with, and the superuser is not.
 *
 * The host is empty until there is a machine, and the tab says so rather than naming an address
 * that reaches nothing.
 */
@Component({
  selector: 'blcks-postgresql-standalone-endpoints',
  imports: [CopyButton, EnvironmentPicker, SecretValue],
  templateUrl: './postgresql-standalone-endpoints.html',
})
export class PostgresqlStandaloneEndpoints {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** The database the general way connects to; every instance holds it. */
  protected readonly maintenanceDatabase = MAINTENANCE_DATABASE;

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
      this.picked() ?? this.environment() ?? this.service()?.endpoints[0]?.environmentId ?? null,
  );

  /** The environments the instance runs in, as the shared picker takes them. */
  protected readonly choices = computed<ServiceEnvironment[]>(() =>
    (this.service()?.endpoints ?? []).map((endpoint) => ({
      deploymentId: endpoint.deployment,
      environmentId: endpoint.environmentId,
      environmentName: endpoint.environmentName,
    })),
  );

  protected readonly selected = computed<PostgresqlEndpointResponse | null>(
    () =>
      this.service()?.endpoints.find(
        (endpoint) => endpoint.environmentId === this.selectedEnvironment(),
      ) ?? null,
  );

  /**
   * An empty host renders as `-`, the way an absent value does everywhere else in the console.
   * `||` rather than `??`: an environment with no machine yet answers the empty string, not null.
   */
  protected readonly host = computed(() => this.selected()?.host || '-');

  /**
   * The superuser password of the picked environment's cluster; every environment has its own.
   * Empty while there is no cluster, and the template shows a dash rather than a secret that
   * would copy as nothing.
   */
  protected readonly password = computed(() => this.selected()?.password || '');

  /** The instance first, then a database per sub tab, in the order the environment lists them. */
  protected readonly ways = computed<EndpointWay[]>(() => [
    { id: GENERAL, label: this.t().postgresql.endpoints.way.general, database: null },
    ...(this.selected()?.databases ?? []).map((database) => ({
      id: `database:${database.name}`,
      label: database.name,
      database,
    })),
  ]);

  /** Null until a sub tab is opened; the instance is what the tab shows until then. */
  private readonly opened = signal<string | null>(null);

  /** A database that was dropped while its sub tab was open falls back to the instance. */
  protected readonly activeWay = computed<EndpointWay>(() => {
    const ways = this.ways();
    return ways.find((way) => way.id === this.opened()) ?? ways[0];
  });

  /** Who the open way connects as, and to which database; the two differ in both. */
  protected readonly description = computed(() => {
    const database = this.activeWay().database;
    const messages = this.t().postgresql.endpoints;
    return database
      ? this.translations.format(messages.describeDatabase, { database: database.name })
      : this.translations.format(messages.describeGeneral, { database: MAINTENANCE_DATABASE });
  });

  protected openWay(way: EndpointWay): void {
    this.opened.set(way.id);
  }

  /**
   * One database of the instance as a jdbc url, which is what a driver on the jvm is configured
   * with. The account is not part of it: a jdbc driver takes the user and the password beside the
   * url, and the rows above hold them. Null until the chosen environment has a machine to name -
   * a url with no host in it reaches nothing.
   */
  protected jdbcUrl(database: string = MAINTENANCE_DATABASE): string | null {
    const service = this.service();
    const host = this.selected()?.host;
    return service && host ? `jdbc:postgresql://${host}:${service.port}/${database}` : null;
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.picked.set(environmentId);
  }
}
