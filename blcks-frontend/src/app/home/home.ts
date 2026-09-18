import { Component, computed, inject } from '@angular/core';

import { DeploymentListOverview } from '../deployments/deployment-list-overview/deployment-list-overview';
import { EnvironmentListOverview } from '../environments/environment-list-overview/environment-list-overview';
import { Whoami } from '../whoami';
import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { ServiceListOverview } from '../services/service-list-overview/service-list-overview';
import { usePageTitle } from '../shared';

@Component({
  selector: 'blcks-home',
  imports: [PageHeader, ServiceListOverview, DeploymentListOverview, EnvironmentListOverview],
  templateUrl: './home.html',
})
export class Home {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;
  private readonly whoami = inject(Whoami);

  /** `Account <tenant>` once whoami answers, the plain fallback before. */
  protected readonly title = computed(() => {
    const tenant = this.whoami.tenant();
    return tenant
      ? this.translations.format(this.t().home.tenantTitle, { name: tenant })
      : this.t().home.title;
  });

  constructor() {
    usePageTitle(() => this.title());
  }
}
