import { Component } from '@angular/core';

import { DomainListOverview } from '../domains/domain-list-overview/domain-list-overview';
import { PageHeader } from '../page-header/page-header';
import { ServiceListOverview } from '../services/service-list-overview/service-list-overview';

@Component({
  selector: 'blcks-home',
  imports: [PageHeader, ServiceListOverview, DomainListOverview],
  templateUrl: './home.html',
})
export class Home {}
