import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PageResponse, PagesControllerService } from '../api';
import { type Messages } from '../i18n';
import { EditableService } from '../services/editable-service';
import { ServiceTypeView } from '../services/service-type-view';

@Injectable()
export class PagesTypeView implements ServiceTypeView<PageResponse> {
  private readonly pagesService = inject(PagesControllerService);

  readonly type = 'pages';

  load(id: string): Observable<PageResponse> {
    return this.pagesService.getPage(id);
  }

  forConfiguration(page: PageResponse): EditableService {
    return {
      ...page,
      domains: page.domains.map(
        (assigned) =>
          `${assigned.domain.name ?? assigned.domain.id} → ${assigned.environment.name ?? assigned.environment.id}`,
      ),
    };
  }

  errorText(messages: Messages): string {
    return messages.pages.view.errorText;
  }
}
