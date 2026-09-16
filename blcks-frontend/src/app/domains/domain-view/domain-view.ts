import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, RequestState, type TabEntry, TabNav } from '../../shared';
import { DomainDelete } from '../domain-delete/domain-delete';
import { DomainStore } from '../domain-store';

/** The tabs of a domain, matching the child routes in domains.routes.ts. */
const DOMAIN_TABS: readonly TabEntry[] = [
  {
    path: 'configuration',
    label: (messages) => messages.domains.view.tab.configuration,
    help: (messages) => messages.domains.view.tabHelp.configuration,
  },
  {
    path: 'verify',
    label: (messages) => messages.domains.view.tab.verify,
    help: (messages) => messages.domains.view.tabHelp.verify,
  },
];

/**
 * The shell of a domain: title, its one action, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose tabs are child
 * routes - `configuration` for the settings, `verify` for the dns verification (see
 * domains.routes.ts).
 *
 * {@link DomainStore}, which this component provides, reads the domain once, so the tabs render
 * from what the shell loaded.
 */
@Component({
  selector: 'blcks-domain-view',
  imports: [RouterOutlet, PageHeader, EntityOverviewPanel, RequestState, TabNav, DomainDelete],
  templateUrl: './domain-view.html',
  providers: [DomainStore],
})
export class DomainView {
  protected readonly t = inject(Translations).messages;

  protected readonly domain = inject(DomainStore).domain;

  protected readonly tabs = DOMAIN_TABS;
}
