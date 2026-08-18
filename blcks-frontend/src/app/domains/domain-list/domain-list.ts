import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

@Component({
  selector: 'blcks-domain-list',
  imports: [RouterLink, ResourceListPage, StatusCell, HealthCell],
  templateUrl: './domain-list.html',
})
export class DomainList {
  protected readonly t = inject(Translations).messages;

  protected readonly domains = loaded<DomainResponse[]>(
    inject(DomainsControllerService).listDomains(),
    [],
  );
}
