import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PageResponse, PagesControllerService } from '../api';
import { ServiceCreator } from '../services/service-creator';

/**
 * Creates services of type `pages` through the pages endpoint, whose typed request
 * takes the name and nothing else - the domains a page serves are connected in the
 * editor afterwards. Registered in blcks.config.ts via `provideServiceCreator`.
 */
@Injectable({ providedIn: 'root' })
export class PagesCreator implements ServiceCreator {
  private readonly pagesService = inject(PagesControllerService);

  create(name: string): Observable<PageResponse> {
    return this.pagesService.createPage({ name });
  }
}
