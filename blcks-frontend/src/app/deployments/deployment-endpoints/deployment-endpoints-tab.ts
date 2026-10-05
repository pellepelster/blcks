import { Component, computed, inject, signal } from '@angular/core';

import {
  JavaSpringControllerService,
  JavaSpringResponse,
  PageResponse,
  PagesControllerService,
  PostgresqlStandaloneControllerService,
  PostgresqlStandaloneResponse,
} from '../../api';
import { JavaSpringEndpoints } from '../../java-spring/java-spring-endpoints/java-spring-endpoints';
import { PageEndpoints } from '../../pages/page-endpoints/page-endpoints';
import { PostgresqlStandaloneEndpoints } from '../../postgresql-standalone/postgresql-standalone-endpoints/postgresql-standalone-endpoints';
import { loadOn } from '../../shared';
import { DeploymentStore } from '../deployment-store';

const POSTGRESQL_STANDALONE = 'postgresql-standalone';
const JAVA_SPRING = 'java-spring';
const PAGES = 'pages';

@Component({
  selector: 'blcks-deployment-endpoints-tab',
  imports: [PostgresqlStandaloneEndpoints, JavaSpringEndpoints, PageEndpoints],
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
    } @else if (type() === PAGES) {
      <blcks-page-endpoints
        [page]="page()"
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
  private readonly pageServices = inject(PagesControllerService);

  protected readonly POSTGRESQL_STANDALONE = POSTGRESQL_STANDALONE;
  protected readonly JAVA_SPRING = JAVA_SPRING;
  protected readonly PAGES = PAGES;

  protected readonly postgresql = signal<PostgresqlStandaloneResponse | null>(null);
  protected readonly javaSpring = signal<JavaSpringResponse | null>(null);
  protected readonly page = signal<PageResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);

  protected readonly type = computed(() => this.store.deployment.value()?.service.type ?? null);

  protected readonly environment = computed(
    () => this.store.deployment.value()?.environment.id ?? null,
  );

  private readonly postgresqlId = computed(() =>
    this.type() === POSTGRESQL_STANDALONE
      ? (this.store.deployment.value()?.service.id ?? null)
      : null,
  );

  private readonly javaSpringId = computed(() =>
    this.type() === JAVA_SPRING ? (this.store.deployment.value()?.service.id ?? null) : null,
  );

  private readonly pageId = computed(() =>
    this.type() === PAGES ? (this.store.deployment.value()?.service.id ?? null) : null,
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
    loadOn(this.pageId, (id) => this.pageServices.getPage(id), {
      loading: this.loading,
      error: this.loadError,
      value: this.page,
    });
  }
}
