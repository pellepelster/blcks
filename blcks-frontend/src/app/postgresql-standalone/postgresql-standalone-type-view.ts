import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneResponse } from '../api';
import { type Messages } from '../i18n';
import { ServiceTypeView } from '../services/service-type-view';

/** How the shared service view sees a postgresql-standalone instance: read through its own endpoint. */
@Injectable()
export class PostgresqlStandaloneTypeView implements ServiceTypeView<PostgresqlStandaloneResponse> {
  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);

  readonly type = 'postgresql-standalone';

  load(id: string): Observable<PostgresqlStandaloneResponse> {
    return this.postgresqlService.getPostgresqlStandaloneService(id);
  }

  errorText(messages: Messages): string {
    return messages.postgresql.view.errorText;
  }
}
