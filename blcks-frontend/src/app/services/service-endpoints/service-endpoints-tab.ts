import { Component, inject } from '@angular/core';

import { JavaSpringResponse, PageResponse, PostgresqlStandaloneResponse } from '../../api';
import { JavaSpringEndpoints } from '../../java-spring/java-spring-endpoints/java-spring-endpoints';
import { PageEndpoints } from '../../pages/page-endpoints/page-endpoints';
import { PostgresqlStandaloneEndpoints } from '../../postgresql-standalone/postgresql-standalone-endpoints/postgresql-standalone-endpoints';
import { injectServiceStore } from '../service-store';

/** The three types, each answering where it is reached in its own words. */
const PAGES = 'pages';
const JAVA_SPRING = 'java-spring';
const POSTGRESQL_STANDALONE = 'postgresql-standalone';

/**
 * The "Endpoints" tab of a service's view: where the service is reached, in the words of its type -
 * a page's addresses per environment, an application's url, an instance's host and accounts. One
 * registration in `service-tabs.ts`, so one component renders whichever type the service is, as
 * the deployment's tab does.
 *
 * Every environment is listed and, where the type offers one, the reader picks, because a service
 * runs in several at once. The shell already read the service and hands the state down.
 */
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
