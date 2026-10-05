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
