import { Component, computed, effect, inject, input, signal } from '@angular/core';

import {
  PostgresqlDatabaseResponse,
  PostgresqlEndpointCredentialsResponse,
  PostgresqlEndpointResponse,
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { CopyButton, loadOn, RequestState, SecretValue } from '../../shared';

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
  readonly database: PostgresqlDatabaseResponse | null;
}

/**
 * The "Endpoints" tab: what a client needs to reach the instance. The port and the superuser's name
 * are the same wherever it runs; the host and the password belong to one environment's cluster.
 * The host is the machine's private address wherever it has one - the instance is reached from
 * inside its environment, not over the public interface - and the controller decides that.
 *
 * Whoever hosts this reads the instance and the state of that read, so the tab shows the same three
 * states either way.
 *
 * [environment] is the one environment this is about, for a host that already chose it, as a
 * deployment's log and metrics tabs do. Left null, the reader picks between the environments the
 * instance runs in.
 *
 * Who connects is a local sub tab in the style of a page's publish tab: plain state rather than a
 * router child, so the address of the tab stays as it is. "General" holds the superuser, and one
 * sub tab per database holds the admin account blcks created with it, which is what an application
 * connects with.
 *
 * The host is empty until there is a server, and the tab says so rather than naming an address that
 * reaches nothing.
 *
 * The instance carries no password. The passwords of the chosen environment are read from the
 * credentials endpoint when this renders, and nowhere else; until they are there, a password reads
 * as `-`.
 */
@Component({
  selector: 'blcks-postgresql-standalone-endpoints',
  imports: [CopyButton, EnvironmentScope, RequestState, SecretValue],
  templateUrl: './postgresql-standalone-endpoints.html',
})
export class PostgresqlStandaloneEndpoints {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;
  private readonly postgresqlServices = inject(PostgresqlStandaloneControllerService);

  /** The database the general way connects to; every instance holds it. */
  protected readonly maintenanceDatabase = MAINTENANCE_DATABASE;

  readonly service = input.required<PostgresqlStandaloneResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);
  readonly environment = input<string | null>(null);

  /**
   * Which environment this is about. The instance's own answer carries the environments it runs
   * in, one endpoint each, so the choice is given them rather than reading the deployments.
   */
  protected readonly choice = new ServiceEnvironmentChoice();

  private readonly selectedEnvironment = this.choice.selected;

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
   * What the passwords are read for: the service and the picked environment, as one string. A
   * string, so a new read of the service with the same id and environment does not read them again.
   */
  private readonly credentialsKey = computed(() => {
    const id = this.service()?.id;
    const environmentId = this.selectedEnvironment();
    return id && environmentId ? `${id}/${environmentId}` : null;
  });

  private readonly credentials = signal<PostgresqlEndpointCredentialsResponse[]>([]);
  private readonly credentialsLoading = signal(true);
  private readonly credentialsError = signal(false);

  /** The passwords of the picked environment's cluster; every environment has its own. */
  private readonly selectedCredentials = computed(
    () =>
      this.credentials().find((entry) => entry.environmentId === this.selectedEnvironment()) ??
      null,
  );

  /**
   * The superuser password of the picked environment's cluster. Empty while there is no cluster or
   * the passwords are not read yet, and the template shows a dash rather than a secret that would
   * copy as nothing.
   */
  protected readonly password = computed(() => this.selectedCredentials()?.password || '');

  /** The instance first, then a database per sub tab, in the order the service configures them. */
  protected readonly ways = computed<EndpointWay[]>(() => [
    { id: GENERAL, label: this.t().postgresql.endpoints.way.general, database: null },
    ...(this.selected() ? (this.service()?.databases ?? []) : []).map((database) => ({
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

  /** The password of a database's admin account on the picked environment's cluster; empty while unknown. */
  protected adminPassword(database: string): string {
    return (
      this.selectedCredentials()?.databases.find((entry) => entry.name === database)
        ?.adminPassword || ''
    );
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

  constructor() {
    loadOn(
      this.credentialsKey,
      (key) => {
        const [id, environmentId] = key.split('/');
        return this.postgresqlServices.getPostgresqlStandaloneCredentials(id, environmentId);
      },
      { loading: this.credentialsLoading, error: this.credentialsError, value: this.credentials },
    );

    // the host's environment, where there is one: then nothing is picked and nothing is offered
    effect(() => this.choice.fix(this.environment()));

    effect(() =>
      this.choice.set(
        (this.service()?.endpoints ?? []).map((endpoint) => ({
          deploymentId: endpoint.deployment,
          environmentId: endpoint.environmentId,
          environmentName: endpoint.environmentName,
          deployed: true,
        })),
      ),
    );
  }
}
