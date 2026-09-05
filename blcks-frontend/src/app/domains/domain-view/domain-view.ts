import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, RequestState } from '../../shared';
import { DomainStore } from '../domain-store';

/**
 * Read-only shell for a domain, like the pages view: title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose
 * tabs are child routes - `configuration` hosts the domain's settings,
 * `verify` the DNS verification (see domains.routes.ts).
 *
 * The domain is read once by {@link DomainStore}, which this component provides, so the tabs
 * below render from what this shell already loaded.
 */
@Component({
  selector: 'blcks-domain-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    RequestState,
  ],
  templateUrl: './domain-view.html',
  providers: [DomainStore],
})
export class DomainView {
  protected readonly t = inject(Translations).messages;

  protected readonly domain = inject(DomainStore).domain;
}
