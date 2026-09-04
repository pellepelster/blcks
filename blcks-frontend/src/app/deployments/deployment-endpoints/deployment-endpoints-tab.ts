import { Component, computed, inject, signal } from '@angular/core';

import {
  JavaSpringControllerService,
  JavaSpringResponse,
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
} from '../../api';
import { JavaSpringEndpoints } from '../../java-spring/java-spring-endpoints/java-spring-endpoints';
import { PostgresqlStandaloneEndpoints } from '../../postgresql-standalone/postgresql-standalone-endpoints/postgresql-standalone-endpoints';
import { loadOn } from '../../shared';
import { DeploymentStore } from '../deployment-store';

/** The two types that answer where a rollout of them is reached; see deployment-tabs.ts. */
const POSTGRESQL_STANDALONE = 'postgresql-standalone';
const JAVA_SPRING = 'java-spring';

/**
 * The "Endpoints" tab of a deployment's view: where this one rollout is reached.
 *
 * Two types answer that in their own words - a host, a port and an account for an instance, a url
 * for an application - and the tab is registered once, so this reads the deployment's type and
 * renders the one that belongs to it. Only the type's own service is read: the other request is
 * never made.
 *
 * The reader chooses nothing: a deployment runs in exactly one environment and its page already
 * says which, so the environment is handed down and both components show that one alone - the way
 * the log and metrics tabs work.
 *
 * Which deployments carry this tab is stated once, in the registration; see deployment-tabs.ts.
 */
@Component({
  selector: 'blcks-deployment-endpoints-tab',
  imports: [PostgresqlStandaloneEndpoints, JavaSpringEndpoints],
  template: `
    @if (type() === POSTGRESQL_STANDALONE) {
      <blcks-postgresql-standalone-endpoints
        [service]="postgresql()"
        [loading]="loading()"
        [loadError]="loadError()"
        [environment]="environment()"
      />
    } @else if (type() === JAVA_SPRING) {
      <blcks-java-spring-endpoints
        [service]="javaSpring()"
        [loading]="loading()"
        [loadError]="loadError()"
        [environment]="environment()"
      />
    }
  `,
})
export class DeploymentEndpointsTab {
  private readonly store = inject(DeploymentStore);
  private readonly postgresqlServices = inject(PostgresqlStandaloneControllerService);
  private readonly javaSpringServices = inject(JavaSpringControllerService);

  protected readonly POSTGRESQL_STANDALONE = POSTGRESQL_STANDALONE;
  protected readonly JAVA_SPRING = JAVA_SPRING;

  protected readonly postgresql = signal<PostgresqlStandaloneResponse | null>(null);
  protected readonly javaSpring = signal<JavaSpringResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  /** What the deployment is of, which decides which of the two is rendered and read. */
  protected readonly type = computed(() => this.store.deployment.value()?.service.type ?? null);

  /** The one environment this rollout runs in; the tab shows that one and offers no choice. */
  protected readonly environment = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );

  /**
   * The service the rollout is of, named by the deployment the shell already read, and only for
   * the type that is rendered - so a deployment of one type never asks for the other.
   */
  private readonly postgresqlId = computed(() =>
    this.type() === POSTGRESQL_STANDALONE
      ? (this.store.deployment.value()?.service.id ?? null)
      : null,
  );

  private readonly javaSpringId = computed(() =>
    this.type() === JAVA_SPRING ? (this.store.deployment.value()?.service.id ?? null) : null,
  );

  constructor() {
    loadOn(this.postgresqlId, (id) => this.postgresqlServices.getPostgresqlStandaloneService(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.postgresql,
    });
    loadOn(this.javaSpringId, (id) => this.javaSpringServices.getJavaSpringService(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.javaSpring,
    });
  }
}
