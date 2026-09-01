import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { DomainResponse, DomainsControllerService } from '../api';
import { loaded } from '../shared';

/**
 * The domain behind `/domains/:id`, read once for the view shell and the tabs under it, so a
 * tab renders what the view already holds instead of asking for the same domain again.
 */
@Injectable()
export class DomainStore {
  private readonly domainsService = inject(DomainsControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly domain = loaded<DomainResponse | null>(this.domainsService.getDomain(this.id), null);
}
