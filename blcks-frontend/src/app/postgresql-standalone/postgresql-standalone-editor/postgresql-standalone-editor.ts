import { Component, inject } from '@angular/core';

import {
  PostgresqlDatabaseRequest,
  PostgresqlDatabaseUserRequest,
  PostgresqlStandaloneControllerService,
} from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

/**
 * Editor for services of type `postgresql-standalone`: hosts the generic {@link ServiceEditor}
 * scoped to the type, reading and saving through the postgresql-standalone endpoints.
 *
 * What can be changed is what is inside the instance - the databases it holds, each with the
 * users that may reach it. The name and the major version are chosen on create and rendered
 * readonly.
 */
@Component({
  selector: 'blcks-postgresql-standalone-editor',
  imports: [ServiceEditor],
  templateUrl: './postgresql-standalone-editor.html',
})
export class PostgresqlStandaloneEditor {
  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);

  protected readonly loadService: ServiceLoader = (id) =>
    this.postgresqlService.getPostgresqlStandaloneService(id);

  protected readonly saveService: ServiceSaver = (id, configuration) =>
    this.postgresqlService.updatePostgresqlStandaloneService(id, {
      databases: toDatabaseRequests(configuration['databases']),
    });
}

/** The list option's items, each holding the attributes its card was filled with. */
function toDatabaseRequests(databases: unknown): PostgresqlDatabaseRequest[] {
  if (!Array.isArray(databases)) {
    return [];
  }
  return databases.map((item: Record<string, unknown>) => ({
    name: String(item['name'] ?? ''),
    users: toUserRequests(item['users']),
  }));
}

/** The users nested in one database's card. */
function toUserRequests(users: unknown): PostgresqlDatabaseUserRequest[] {
  if (!Array.isArray(users)) {
    return [];
  }
  return users.map((item: Record<string, unknown>) => ({
    name: String(item['name'] ?? ''),
    admin: item['admin'] === true,
    read: item['read'] === true,
    write: item['write'] === true,
  }));
}
