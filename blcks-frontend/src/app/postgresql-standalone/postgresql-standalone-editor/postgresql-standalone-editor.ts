import { Component, inject } from '@angular/core';

import {
  PostgresqlDatabaseRequest,
  PostgresqlDatabaseUserRequest,
  PostgresqlStandaloneControllerService,
} from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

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
      backupRetentionDays: Number(configuration['backupRetentionDays']),
    });
}

function toDatabaseRequests(databases: unknown): PostgresqlDatabaseRequest[] {
  if (!Array.isArray(databases)) {
    return [];
  }
  return databases.map((item: Record<string, unknown>) => ({
    name: String(item['name'] ?? ''),
    users: toUserRequests(item['users']),
  }));
}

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
