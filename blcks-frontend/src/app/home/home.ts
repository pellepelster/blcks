import { Component, computed, inject } from '@angular/core';

import { DomainListOverview } from '../domains/domain-list-overview/domain-list-overview';
import { Whoami } from '../whoami';
import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { ServerListOverview } from '../servers/server-list-overview/server-list-overview';
import { ServiceListOverview } from '../services/service-list-overview/service-list-overview';

@Component({
  selector: 'blcks-home',
  imports: [PageHeader, ServiceListOverview, DomainListOverview, ServerListOverview],
  templateUrl: './home.html',
})
export class Home {
  protected readonly t = inject(Translations).messages;
  private readonly whoami = inject(Whoami);

  protected readonly title = computed(() => this.whoami.tenant() ?? this.t().home.title);
}
