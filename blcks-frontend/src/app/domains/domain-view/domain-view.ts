import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, loaded } from '../../shared';

/**
 * Read-only shell for a domain, like the pages view: title, the shared
 * {@link EntityOverviewPanel} summary card, then a secondary navigation whose
 * tabs are child routes - `configuration` hosts the domain's settings,
 * `verify` the DNS verification (see domains.routes.ts).
 */
@Component({
  selector: 'blcks-domain-view',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, PageHeader, EntityOverviewPanel],
  templateUrl: './domain-view.html',
})
export class DomainView {
  protected readonly t = inject(Translations).messages;

  protected readonly domain = loaded<DomainResponse | null>(
    inject(DomainsControllerService).getDomain(inject(ActivatedRoute).snapshot.paramMap.get('id')!),
    null,
  );
}
