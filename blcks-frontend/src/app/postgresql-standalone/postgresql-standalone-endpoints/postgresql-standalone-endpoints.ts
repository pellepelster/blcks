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

const MAINTENANCE_DATABASE = 'postgres';

const GENERAL = 'general';

interface EndpointWay {
  readonly id: string;
  readonly label: string;
  readonly database: PostgresqlDatabaseResponse | null;
}

@Component({
  selector: 'blcks-postgresql-standalone-endpoints',
  imports: [CopyButton, EnvironmentScope, RequestState, SecretValue],
  templateUrl: './postgresql-standalone-endpoints.html',
})
export class PostgresqlStandaloneEndpoints {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;
  private readonly postgresqlServices = inject(PostgresqlStandaloneControllerService);

  protected readonly maintenanceDatabase = MAINTENANCE_DATABASE;

  readonly service = input.required<PostgresqlStandaloneResponse | null>();
  readonly loading = input(false);
  readonly loadError = input(false);
  readonly environment = input<string | null>(null);

  protected readonly choice = new ServiceEnvironmentChoice();

  private readonly selectedEnvironment = this.choice.selected;

  protected readonly selected = computed<PostgresqlEndpointResponse | null>(
    () =>
      this.service()?.endpoints.find(
        (endpoint) => endpoint.environmentId === this.selectedEnvironment(),
      ) ?? null,
  );

  protected readonly host = computed(() => this.selected()?.host || '-');

  private readonly credentialsKey = computed(() => {
    const id = this.service()?.id;
    const environmentId = this.selectedEnvironment();
    return id && environmentId ? `${id}/${environmentId}` : null;
  });

  private readonly credentials = signal<PostgresqlEndpointCredentialsResponse[]>([]);
  private readonly credentialsLoading = signal(true);
  private readonly credentialsError = signal(false);

  private readonly selectedCredentials = computed(
    () =>
      this.credentials().find((entry) => entry.environmentId === this.selectedEnvironment()) ??
      null,
  );

  protected readonly password = computed(() => this.selectedCredentials()?.password || '');

  protected readonly ways = computed<EndpointWay[]>(() => [
    { id: GENERAL, label: this.t().postgresql.endpoints.way.general, database: null },
    ...(this.selected() ? (this.service()?.databases ?? []) : []).map((database) => ({
      id: `database:${database.name}`,
      label: database.name,
      database,
    })),
  ]);

  private readonly opened = signal<string | null>(null);

  protected readonly activeWay = computed<EndpointWay>(() => {
    const ways = this.ways();
    return ways.find((way) => way.id === this.opened()) ?? ways[0];
  });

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

  protected adminPassword(database: string): string {
    return (
      this.selectedCredentials()?.databases.find((entry) => entry.name === database)
        ?.adminPassword || ''
    );
  }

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
