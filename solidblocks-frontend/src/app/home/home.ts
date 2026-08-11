import { Component, inject } from '@angular/core';

import { DomainListOverview } from '../domains/domain-list-overview/domain-list-overview';
import { Translations } from '../i18n';
import { PageHeader } from '../page-header/page-header';
import { ServiceListOverview } from '../services/service-list-overview/service-list-overview';

@Component({
  selector: 'blcks-home',
  imports: [PageHeader, ServiceListOverview, DomainListOverview],
  templateUrl: './home.html',
})
export class Home {
  protected readonly t = inject(Translations).messages;
}
