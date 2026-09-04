import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { formatDisk, formatMemory } from '../../shared';
import { ServerStore } from '../server-store';

/**
 * Read-only shell for one machine, like the domain view: title, what the machine is, then a
 * secondary navigation whose tabs are child routes - `sbom` is what it has installed, and
 * `activity-log` is what blcks did to it (see servers.routes.ts).
 *
 * No {@link EntityOverviewPanel}: a server carries neither a created date nor a status of its own
 * on the wire, so the panel would render an empty card. What a reader wants here instead is the
 * shape of the machine, which the header's subtitle says.
 *
 * The server is read once by {@link ServerStore}, which this component provides, so the tabs below
 * render from what this shell already loaded.
 */
@Component({
  selector: 'blcks-server-view',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, PageHeader],
  templateUrl: './server-view.html',
  providers: [ServerStore],
})
export class ServerView {
  protected readonly t = inject(Translations).messages;

  protected readonly server = inject(ServerStore).server;

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;
}
