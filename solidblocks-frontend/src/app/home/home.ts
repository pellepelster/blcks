import { Component } from '@angular/core';

import { PageHeader } from '../page-header/page-header';
import { ServiceListOverview } from '../services/service-list-overview/service-list-overview';

@Component({
  selector: 'app-home',
  imports: [PageHeader, ServiceListOverview],
  templateUrl: './home.html',
})
export class Home {}
