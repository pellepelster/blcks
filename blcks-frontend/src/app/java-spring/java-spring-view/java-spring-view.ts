import { Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { EntityOverviewPanel, serviceTitle } from '../../shared';
import { JavaSpringStore } from '../java-spring-store';

/**
 * Read-only shell for services of type `java-spring`: what the service is set to run, and what
 * the application says while it runs. Editing it is an action on the service, so it sits in the
 * header's button bar, not among the tabs.
 *
 * The service is read once by {@link JavaSpringStore}, which this component provides, so the
 * tabs below render from what this shell already loaded.
 *
 * Spans the full width, because it is routed outside the section's container: the log tab is a
 * table of lines, and a line that wraps is a line that is read twice.
 */
@Component({
  selector: 'blcks-java-spring-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    ServiceDeploy,
  ],
  templateUrl: './java-spring-view.html',
  providers: [JavaSpringStore],
})
export class JavaSpringView {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly store = inject(JavaSpringStore);

  protected readonly service = computed(() => this.store.view.value().service);
  protected readonly status = computed(() => this.store.view.value().status);

  /** The stored configuration versions, oldest first. */
  private readonly versions = computed(() =>
    [...this.store.view.value().versions].sort((a, b) => a.version - b.version),
  );

  /**
   * The newest version this page does not already show, which is where the history button
   * enters the past. Null while there is only the one version a service is born with.
   */
  protected readonly previousVersion = computed(() => {
    const stored = this.versions().map((entry) => entry.version);
    return stored.length > 1 ? stored[stored.length - 2] : null;
  });

  /**
   * The newest stored version, which is what the service currently is and what deploying it
   * rolls out. Unlike postgresql-standalone this type's response carries no version, so it is
   * read off the history the header already loads. Null until that answer is in - version 0 is
   * a real version and a falsy number, so callers test against null.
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
    const stored = this.versions();
    return stored.length > 0 ? stored[stored.length - 1].version : null;
  });
}
