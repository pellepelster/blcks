import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PostgresqlStandaloneControllerService, PostgresqlStandaloneResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton } from '../../shared';

/**
 * "Connection" tab: what a client needs to reach the instance. The host is the machine the
 * service has deployed right now, so it is empty until there is one - the rest is the service
 * itself and is there from the moment it was created.
 */
@Component({
  selector: 'blcks-postgresql-standalone-connection',
  imports: [CopyButton],
  templateUrl: './postgresql-standalone-connection.html',
})
export class PostgresqlStandaloneConnection {
  protected readonly t = inject(Translations).messages;

  private readonly postgresqlService = inject(PostgresqlStandaloneControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly service = signal<PostgresqlStandaloneResponse | null>(null);
  protected readonly loadError = signal(false);

  /** Empty values render as `-`, the way they do everywhere else in the console. */
  protected readonly host = computed(() => this.service()?.host ?? '-');

  /**
   * The instance as one connection string, which is what a client is usually configured with.
   * Null until there is a machine to name - a url with no host in it connects to nothing.
   */
  protected readonly url = computed(() => {
    const service = this.service();
    if (!service?.host) {
      return null;
    }
    return `postgresql://${service.superuser}:${service.password}@${service.host}:${service.port}/postgres`;
  });

  constructor() {
    this.postgresqlService.getPostgresqlStandaloneService(this.id).subscribe({
      next: (service) => this.service.set(service),
      error: () => this.loadError.set(true),
    });
  }
}
