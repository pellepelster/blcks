import { Component, inject } from '@angular/core';
import { map } from 'rxjs';

import { PagesControllerService } from '../../api';
import { ServiceLoader } from '../../services/editable-service';
import { ServiceView } from '../../services/service-view/service-view';

/**
 * "Configuration" tab of the pages view: the generic read-only {@link ServiceView}
 * scoped to `pages`, reading through the pages endpoint so the response can
 * carry pages-specific attributes. The typed domain references are flattened to
 * their names, which is what the read-only rows display.
 */
@Component({
  selector: 'blcks-page-configuration',
  imports: [ServiceView],
  template: ` <blcks-service-view expectedType="pages" [load]="loadPage" /> `,
})
export class PageConfiguration {
  private readonly pagesService = inject(PagesControllerService);

  protected readonly loadPage: ServiceLoader = (id) =>
    this.pagesService.getPage(id).pipe(
      map((page) => ({
        ...page,
        domains: page.domains.map((domain) => domain.name ?? domain.id),
      })),
    );
}
