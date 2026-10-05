import { Component, computed, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  EntityOverviewPanel,
  formatDisk,
  formatMemory,
  OverviewField,
  ProviderTypeLabelPipe,
  RequestState,
  type TabEntry,
  TabNav,
  usePageTitle,
} from '../../shared';
import { ServerStore } from '../server-store';

const SERVER_TABS: readonly TabEntry[] = [
  {
    path: 'sbom',
    label: (messages) => messages.servers.view.tab.sbom,
    help: (messages) => messages.servers.view.tabHelp.sbom,
  },
  {
    path: 'maintenance',
    label: (messages) => messages.servers.view.tab.maintenance,
    help: (messages) => messages.servers.view.tabHelp.maintenance,
  },
  {
    path: 'activity-log',
    label: (messages) => messages.common.tab.activityLog,
    help: (messages) => messages.servers.view.tabHelp.activityLog,
  },
];

@Component({
  selector: 'blcks-server-view',
  imports: [
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    OverviewField,
    ProviderTypeLabelPipe,
    RequestState,
    TabNav,
  ],
  templateUrl: './server-view.html',
  providers: [ServerStore],
})
export class ServerView {
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  protected readonly server = inject(ServerStore).server;

  protected readonly title = computed(() => {
    const server = this.server.value();
    return server
      ? this.translations.format(this.t().servers.view.title, { name: server.name })
      : '';
  });

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  protected readonly tabs = SERVER_TABS;

  constructor() {
    usePageTitle(() => this.title());
  }
}
