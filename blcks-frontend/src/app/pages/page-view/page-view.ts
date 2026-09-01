import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import {
  PageResponse,
  PagesControllerService,
  ServicesControllerService,
  ServiceStatusResponse,
  ServiceVersionResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { EntityOverviewPanel } from '../../shared';

/**
 * Read-only shell for services of type `pages`, AWS-console style: title with
 * the edit and deploy actions, the shared {@link EntityOverviewPanel} summary card,
 * then a secondary navigation whose tabs are child routes - `configuration` hosts
 * the pages-scoped {@link PageConfiguration}, `publish` the publishing add-ons
 * (see pages.routes.ts). Reads the dedicated pages endpoint, whose response
 * carries the pages-specific attributes.
 */
@Component({
  selector: 'blcks-page-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    ServiceDeploy,
  ],
  templateUrl: './page-view.html',
})
export class PageView {
  protected readonly t = inject(Translations).messages;

  private readonly pagesService = inject(PagesControllerService);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** The page backing the summary card; stays null when the load fails. */
  protected readonly service = signal<PageResponse | null>(null);
  /** Latest status/health for the summary card; stays null when the status load fails. */
  protected readonly status = signal<ServiceStatusResponse | null>(null);
  /** The stored configuration versions, oldest first; empty when the load fails. */
  private readonly versions = signal<ServiceVersionResponse[]>([]);

  /**
   * The newest stored version, which is what the service currently is and what deploying it
   * rolls out. The pages response carries no version, so it is read off the history. Null
   * until that answer is in - version 0 is a real version and a falsy number, so callers
   * test against null.
   */
  protected readonly currentVersion = computed(() => {
    const stored = this.versions();
    return stored.length > 0 ? stored[stored.length - 1].version : null;
  });

  constructor() {
    this.pagesService.getPage(this.id).subscribe({
      next: (page) => this.service.set(page),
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
