import { Component, computed, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  EntityOverviewPanel,
  RequestState,
  type TabEntry,
  TabNav,
  usePageTitle,
} from '../../shared';
import { DomainDelete } from '../domain-delete/domain-delete';
import { DomainStore } from '../domain-store';

/** The tabs of a domain, matching the child routes in domains.routes.ts. */
const DOMAIN_TABS: readonly TabEntry[] = [
  {
    path: 'configuration',
    label: (messages) => messages.common.tab.configuration,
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
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  protected readonly domain = inject(DomainStore).domain;

  /** The kind and the name, like the heading of every entity view; empty until it is read. */
  protected readonly title = computed(() => {
    const domain = this.domain.value();
    return domain
      ? this.translations.format(this.t().domains.view.title, { name: domain.name })
      : '';
  });

  protected readonly tabs = DOMAIN_TABS;

  constructor() {
    usePageTitle(() => this.title());
  }
}
