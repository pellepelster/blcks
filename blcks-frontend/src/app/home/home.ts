import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';

import { WhoamiControllerService, WhoamiResponse } from '../api';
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

  // toSignal rethrows an errored source; a rejected token must read as "no tenant",
  // not as an uncaught error.
  private readonly whoami = toSignal(
    this.whoamiService
      .whoami()
      .pipe(catchError(() => of<WhoamiResponse>({ authenticated: false }))),
  );

  /** The tenant's name, falling back to the generic label until whoami answers. */
  protected readonly title = computed(() => this.whoami()?.tenant ?? this.t().home.title);
}
