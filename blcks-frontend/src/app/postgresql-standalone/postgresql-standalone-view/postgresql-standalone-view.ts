import { Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { ServiceRotateSecrets } from '../../services/service-rotate-secrets/service-rotate-secrets';
import { EntityOverviewPanel, serviceTitle } from '../../shared';
import { PostgresqlStandaloneStore } from '../postgresql-standalone-store';

/**
 * Shell for services of type `postgresql-standalone`: what the instance is, what a client needs
 * to reach it, what it says while it runs, and takeouts of what it holds. The databases and
 * users can be edited; the name and the PostgreSQL version are chosen on create and fixed
 * afterwards. There is no version history view.
 *
 * The instance is read once by {@link PostgresqlStandaloneStore}, which this component provides,
 * so the tabs below render from what this shell already loaded.
 *
 * Spans the full width, because it is routed outside the section's container: the log tab is a
 * table of lines, and a line that wraps is a line that is read twice. Each tab still caps its own
 * content where reading it wide would not help.
 */
@Component({
  selector: 'blcks-postgresql-standalone-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    ServiceDeploy,
    ServiceRotateSecrets,
  ],
  templateUrl: './postgresql-standalone-view.html',
  providers: [PostgresqlStandaloneStore],
})
export class PostgresqlStandaloneView {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly store = inject(PostgresqlStandaloneStore);

  protected readonly service = computed(() => this.store.view.value().service);
  protected readonly status = computed(() => this.store.view.value().status);

  /**
   * The newest stored configuration version, which is what deploying rolls out. Not the
   * response's `version` - that is the PostgreSQL major version the instance runs. Null until
   * the history is in - version 0 is a real version and a falsy number, so callers test
   * against null.
   */
  /** What this view is of: the kind of service, its name and the version it currently is. */
  protected readonly title = computed(() =>
    serviceTitle(
      this.translations,
      this.service()?.type,
      this.service()?.name,
      this.currentVersion(),
    ),
  );

  protected readonly currentVersion = computed(() => {
    const stored = [...this.store.view.value().versions].sort((a, b) => a.version - b.version);
    return stored.length > 0 ? stored[stored.length - 1].version : null;
  });
}
