import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneListResponse } from '../../api';
import { Translations } from '../../i18n';
import { ResourceListPage, ServiceEnvironmentsCell, loaded, serviceListTitle } from '../../shared';

@Component({
  selector: 'blcks-postgresql-standalone-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell],
  templateUrl: './postgresql-standalone-list.html',
})
export class PostgresqlStandaloneList {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** "postgresql services", named the way a reader knows the type. */
  protected readonly title = computed(() =>
    serviceListTitle(this.translations, 'postgresql-standalone'),
  );

  protected readonly services = loaded<PostgresqlStandaloneListResponse[]>(
    inject(PostgresqlStandaloneControllerService).listPostgresqlStandaloneServices(),
    [],
  );
}
