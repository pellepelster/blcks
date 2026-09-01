import { Component, inject } from '@angular/core';
import { map } from 'rxjs';

import { PagesControllerService } from '../../api';
import { EnvironmentEntityValue } from '../../dynamic-form';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

/**
 * Editor for services of type `pages`: hosts the generic {@link ServiceEditor}
 * scoped to the type, reading and saving through the pages endpoints so the
 * response can carry pages-specific attributes. The typed domain references are
 * flattened to `{entity, environment}` id pairs - the value the domains picker works
 * on, and what the update posts back as its explicit `domains` attribute. Pages-specific
 * components go through its `[before-form]` / `[after-form]` slots when needed.
 */
@Component({
  selector: 'blcks-page-editor',
  imports: [ServiceEditor],
  templateUrl: './page-editor.html',
})
export class PageEditor {
  private readonly pagesService = inject(PagesControllerService);

  protected readonly loadPage: ServiceLoader = (id) =>
    this.pagesService
      .getPage(id)
      .pipe(
        map((page) => ({
          ...page,
          domains: page.domains.map((assigned) => ({
            entity: assigned.domain.id,
            environment: assigned.environment.id,
          })),
        })),
      );

  protected readonly savePage: ServiceSaver = (id, configuration) =>
    this.pagesService.updatePage(id, {
      domains: ((configuration['domains'] as EnvironmentEntityValue[]) ?? []).map((assigned) => ({
        domain: assigned.entity,
        environment: assigned.environment,
      })),
    });
}
