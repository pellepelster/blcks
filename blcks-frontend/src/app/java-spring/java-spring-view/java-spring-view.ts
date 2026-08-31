import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import {
  JavaSpringControllerService,
  JavaSpringResponse,
  ServicesControllerService,
  ServiceStatusResponse,
  ServiceVersionResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { EntityOverviewPanel } from '../../shared';

/**
 * Read-only shell for services of type `java-spring`: what the service is set to run, and what
 * the application says while it runs. Editing it is an action on the service, so it sits in the
 * header's button bar, not among the tabs.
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
})
export class JavaSpringView {
  protected readonly t = inject(Translations).messages;

  private readonly javaSpringService = inject(JavaSpringControllerService);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The service backing the summary card; stays null when the load fails. */
  protected readonly service = signal<JavaSpringResponse | null>(null);
  /** Latest status/health for the summary card; stays null when the status load fails. */
  protected readonly status = signal<ServiceStatusResponse | null>(null);
  /** The stored configuration versions, oldest first; empty when the load fails. */
  private readonly versions = signal<ServiceVersionResponse[]>([]);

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
  protected readonly currentVersion = computed(() => {
    const stored = this.versions();
    return stored.length > 0 ? stored[stored.length - 1].version : null;
  });

  constructor() {
    this.javaSpringService.getJavaSpringService(this.id).subscribe({
      next: (service) => this.service.set(service),
      error: () => this.service.set(null),
    });
    this.serviceService.getServiceStatus(this.id).subscribe({
      next: (status) => this.status.set(status),
      error: () => this.status.set(null),
    });
    this.serviceService.getServiceVersions(this.id).subscribe({
      next: (versions) => this.versions.set([...versions].sort((a, b) => a.version - b.version)),
      error: () => this.versions.set([]),
    });
  }
}
