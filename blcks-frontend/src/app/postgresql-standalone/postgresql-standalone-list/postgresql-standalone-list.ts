import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PostgresqlStandaloneControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  Paginator,
  ResourceListPage,
  ServiceEnvironmentsCell,
  serviceListTitle,
  STATUS_POLL_MS,
} from '../../shared';

/** How many services one page holds. */
const PAGE_SIZE = 25;

@Component({
  selector: 'blcks-postgresql-standalone-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell, Paginator],
  templateUrl: './postgresql-standalone-list.html',
})
export class PostgresqlStandaloneList {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** "postgresql services", named the way a reader knows the type. */
  protected readonly title = computed(() =>
    serviceListTitle(this.translations, 'postgresql-standalone'),
  );

  private readonly postgresqlStandaloneControllerService = inject(
    PostgresqlStandaloneControllerService,
  );

  protected readonly services = pagedList(
    (page, pageSize) =>
      this.postgresqlStandaloneControllerService.listPostgresqlStandaloneServices(page, pageSize),
    { pageSize: PAGE_SIZE, pollMs: STATUS_POLL_MS },
  );
}
