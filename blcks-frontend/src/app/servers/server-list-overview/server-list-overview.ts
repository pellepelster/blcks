import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServersControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, pagedList, ResourceListSection, StatusCell } from '../../shared';

/** How many rows the overview shows before the full list takes over. */
const OVERVIEW_SIZE = 5;

/**
 * An embeddable read-only servers overview in the shared {@link ResourceListSection} shell: a
 * labelled hairline rule with the count and the add action, then the card table. Router links are
 * absolute, so any view can host it; the server itself is managed in the server view.
 *
 * The columns say whether a server is there and well: its type, what the provisioner last did, and
 * whether it answers. What runs on it is a column of the full list at /servers, which reads the
 * deployments beside the servers, while this section is one request.
 */
@Component({
  selector: 'blcks-server-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './server-list-overview.html',
})
export class ServerListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly serversService = inject(ServersControllerService);

  /**
   * The first page alone: an overview shows a few rows and the full list is one link away. The
   * count beside the title is the whole list, which the page's own total reports.
   */
  protected readonly servers = pagedList(
    (page, pageSize) => this.serversService.listServers(page, pageSize),
    { pageSize: OVERVIEW_SIZE },
  );

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().servers.listOverview;
    return this.servers.loading() || this.servers.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.servers.total());
  });
}
