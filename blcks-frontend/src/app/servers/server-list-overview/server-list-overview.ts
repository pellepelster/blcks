import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { ServerResponse, ServersControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListSection, StatusCell } from '../../shared';

/**
 * Embeddable read-only servers overview: the shared {@link ResourceListSection} shell
 * - a labeled hairline rule with count and the add action, then the card table.
 * Router links are absolute, so any view can host it; the machine itself is managed in
 * the server view.
 *
 * The columns are what says whether a machine is there and well - its type, what the
 * provisioner last did to it, and whether it answers. What runs on it is a column of
 * the full list at /servers, because that needs the deployments read beside the
 * servers and this section is one request.
 */
@Component({
  selector: 'blcks-server-list-overview',
  imports: [RouterLink, ResourceListSection, StatusCell, HealthCell],
  templateUrl: './server-list-overview.html',
})
export class ServerListOverview {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  protected readonly servers = loaded<ServerResponse[]>(
    inject(ServersControllerService).listServers(),
    [],
  );

  protected readonly subtitle = computed(() => {
    const messages = this.translations.messages().servers.listOverview;
    return this.servers.loading() || this.servers.error()
      ? messages.subtitle
      : this.translations.plural(messages.count, this.servers.value().length);
  });
}
