import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';

import { WhoamiControllerService } from '../api';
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
  private readonly whoamiService = inject(WhoamiControllerService);

  private readonly whoami = toSignal(this.whoamiService.whoami());

  /** The tenant's name, falling back to the generic label until whoami answers. */
  protected readonly title = computed(() => this.whoami()?.tenant ?? this.t().home.title);
}
