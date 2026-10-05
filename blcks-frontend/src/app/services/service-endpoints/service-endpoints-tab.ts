import { Component, inject } from '@angular/core';

import { JavaSpringResponse, PageResponse, PostgresqlStandaloneResponse } from '../../api';
import { JavaSpringEndpoints } from '../../java-spring/java-spring-endpoints/java-spring-endpoints';
import { PageEndpoints } from '../../pages/page-endpoints/page-endpoints';
import { PostgresqlStandaloneEndpoints } from '../../postgresql-standalone/postgresql-standalone-endpoints/postgresql-standalone-endpoints';
import { injectServiceStore } from '../service-store';

const PAGES = 'pages';
const JAVA_SPRING = 'java-spring';
const POSTGRESQL_STANDALONE = 'postgresql-standalone';

@Component({
  selector: 'blcks-service-endpoints-tab',
  imports: [PageEndpoints, JavaSpringEndpoints, PostgresqlStandaloneEndpoints],
  template: `
    @switch (store.type) {
      @case (PAGES) {
        <blcks-page-endpoints
          [page]="pages()"
          [loading]="store.view.loading()"
          [loadError]="store.view.error()"
        />
      }
      @case (JAVA_SPRING) {
        <blcks-java-spring-endpoints
          [service]="javaSpring()"
          [loading]="store.view.loading()"
          [loadError]="store.view.error()"
        />
      }
      @case (POSTGRESQL_STANDALONE) {
        <blcks-postgresql-standalone-endpoints
          [service]="postgresql()"
          [loading]="store.view.loading()"
          [loadError]="store.view.error()"
        />
      }
    }
  `,
})
export class ServiceEndpointsTab {
  protected readonly PAGES = PAGES;
  protected readonly JAVA_SPRING = JAVA_SPRING;
  protected readonly POSTGRESQL_STANDALONE = POSTGRESQL_STANDALONE;

  protected readonly store = injectServiceStore();

  protected readonly pages = () => this.store.service() as PageResponse | null;
  protected readonly javaSpring = () => this.store.service() as JavaSpringResponse | null;
  protected readonly postgresql = () => this.store.service() as PostgresqlStandaloneResponse | null;
}
