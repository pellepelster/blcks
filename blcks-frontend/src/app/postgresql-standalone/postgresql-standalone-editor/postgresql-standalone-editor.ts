import { Component, inject } from '@angular/core';

import {
  PostgresqlDatabaseRequest,
  PostgresqlDatabaseUserRequest,
  PostgresqlStandaloneControllerService,
} from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

/**
 * The editor for services of type `postgresql-standalone`: it hosts the generic
 * {@link ServiceEditor} scoped to the type, reading and saving through the postgresql-standalone
 * endpoints.
 *
 * What can change is what is inside the instance - the databases it holds and the users that may
 * reach them - and how far back its backups reach. The name and the major version are chosen on
 * create and rendered readonly.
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
      // the number input holds what was typed; the endpoint bounds the window, so a value it
      // cannot take is refused against the field rather than corrected here
      backupRetentionDays: Number(configuration['backupRetentionDays']),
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
