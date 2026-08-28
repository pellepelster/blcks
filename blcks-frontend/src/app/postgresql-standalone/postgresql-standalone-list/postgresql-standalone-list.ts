import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneResponse } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

@Component({
  selector: 'blcks-postgresql-standalone-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell],
  templateUrl: './postgresql-standalone-list.html',
})
export class PostgresqlStandaloneList {
  protected readonly t = inject(Translations).messages;

  protected readonly services = loaded<PostgresqlStandaloneResponse[]>(
    inject(PostgresqlStandaloneControllerService).listPostgresqlStandaloneServices(),
    [],
  );
}
