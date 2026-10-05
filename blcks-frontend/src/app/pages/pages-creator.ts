import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { PageResponse, PagesControllerService } from '../api';
import { ServiceCreator } from '../services/service-creator';

@Injectable({ providedIn: 'root' })
export class PagesCreator implements ServiceCreator {
  private readonly pagesService = inject(PagesControllerService);

  create(name: string): Observable<PageResponse> {
    return this.pagesService.createPage({ name });
  }
}
