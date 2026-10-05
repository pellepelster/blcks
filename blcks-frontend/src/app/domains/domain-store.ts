import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../api';
import { loaded } from '../shared';

@Injectable()
export class DomainStore {
  private readonly domainsService = inject(DomainsControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly domain = loaded<DomainResponse | null>(this.domainsService.getDomain(this.id), null);
}
