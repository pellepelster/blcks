import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  EntityOverviewPanel,
  formatDisk,
  formatMemory,
  OverviewField,
  RequestState,
} from '../../shared';
import { ServerStore } from '../server-store';

/**
 * A read-only shell for one server, like the domain view: title, what the server is, then a
 * secondary navigation whose tabs are child routes - `sbom` is what it has installed,
 * `activity-log` what blcks did to it (see servers.routes.ts).
 *
 * The {@link EntityOverviewPanel} carries what the server is doing: what the diff and apply jobs
 * last recorded, and its last health check. It shows no dates, because a server sends none. The
 * shape of the machine - provider, type, cpu, memory and disk - is projected into the same panel.
 *
 * {@link ServerStore}, which this component provides, reads the server once, so the tabs render
 * from what the shell loaded.
 */
@Component({
  selector: 'blcks-server-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    OverviewField,
    RequestState,
  ],
  templateUrl: './server-view.html',
  providers: [ServerStore],
})
export class ServerView {
  protected readonly t = inject(Translations).messages;

  protected readonly server = inject(ServerStore).server;

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;
}
