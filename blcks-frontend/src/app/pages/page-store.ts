import { inject, Injectable } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { forkJoin } from 'rxjs';

import {
  PageResponse,
  PagesControllerService,
  ServicesControllerService,
  ServiceStatusResponse,
  ServiceVersionResponse,
} from '../api';
import { loaded } from '../shared';

/** What the view and its tabs read: the page, its status and its stored versions. */
export interface LoadedPage {
  page: PageResponse | null;
  status: ServiceStatusResponse | null;
  versions: ServiceVersionResponse[];
}

/**
 * The page behind `/services/pages/:id`, loaded once for the shell and every tab under it.
 * Provided by the `:id` route, so a tab reads what the view already holds instead of asking
 * for the same page again on every tab click.
 *
 * The three requests share one state: a tab that rendered the page while the status call
 * failed would show a summary that is missing rather than a page that could not be read.
 */
@Injectable()
export class PageStore {
  private readonly pagesService = inject(PagesControllerService);
  private readonly serviceService = inject(ServicesControllerService);

  readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  readonly view = loaded<LoadedPage>(
    forkJoin({
      page: this.pagesService.getPage(this.id),
      status: this.serviceService.getServiceStatus(this.id),
      versions: this.serviceService.getServiceVersions(this.id),
    }),
    { page: null, status: null, versions: [] },
  );
}
