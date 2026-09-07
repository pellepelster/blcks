import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, RequestState } from '../../shared';
import { DomainStore } from '../domain-store';

/**
 * A read-only shell for a domain, like the pages view: title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are child
 * routes - `configuration` for the settings, `verify` for the dns verification (see
 * domains.routes.ts).
 *
 * {@link DomainStore}, which this component provides, reads the domain once, so the tabs render
 * from what the shell loaded.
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
