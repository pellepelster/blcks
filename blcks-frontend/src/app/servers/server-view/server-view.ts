import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, formatDisk, formatMemory, RequestState } from '../../shared';
import { ServerStore } from '../server-store';

/**
 * Read-only shell for one machine, like the domain view: title, what the machine is, then a
 * secondary navigation whose tabs are child routes - `sbom` is what it has installed, and
 * `activity-log` is what blcks did to it (see servers.routes.ts).
 *
 * The {@link EntityOverviewPanel} carries what the machine is doing - what the diff and apply jobs
 * last recorded, and whether it answered its last health check. It shows no dates: a server sends
 * none over the wire, and the panel leaves that line out rather than rendering it empty. The shape
 * of the machine stays in the header's subtitle.
 *
 * The server is read once by {@link ServerStore}, which this component provides, so the tabs below
 * render from what this shell already loaded.
 */
@Component({
  selector: 'blcks-server-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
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
