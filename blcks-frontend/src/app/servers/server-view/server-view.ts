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

/** The tabs of a server, matching the child routes in servers.routes.ts. */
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

/**
 * A read-only shell for one server, like the domain view: title, what the server is, then a
 * secondary navigation whose tabs are child routes - `sbom` is what it has installed,
 * `maintenance` the kernel it runs and the one it has installed, `activity-log` what blcks did to
 * it (see servers.routes.ts).
 *
 * The {@link EntityOverviewPanel} carries what the server is doing: what the diff and apply jobs
 * last recorded, and its last health check. It shows no dates, because a server sends none. The
 * shape of the machine - provider, type, vcpus, memory and disk - is projected into the same panel.
 *
 * {@link ServerStore}, which this component provides, reads the server once, so the tabs render
 * from what the shell loaded.
 */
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

  /** The kind and the name, like the heading of every entity view; empty until it is read. */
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
