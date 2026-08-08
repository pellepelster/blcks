import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageResponse, PagesControllerService } from '../../api';
import { PageDeploymentHint } from '../page-editor/page-deployment-hint';

/**
 * "Publish" tab of the pages view: everything about publishing the page,
 * currently the hugo deploy target and the address it is served under.
 */
@Component({
  selector: 'app-page-publish',
  imports: [PageDeploymentHint],
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">Could not load the page.</div>
      } @else {
        <app-page-deployment-hint [page]="page()" />
      }
    </div>
  `,
})
export class PagePublish {
  private readonly pagesService = inject(PagesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly page = signal<PageResponse | null>(null);
  protected readonly loadError = signal(false);

  constructor() {
    this.pagesService.getPage(this.id).subscribe({
      next: (page) => this.page.set(page),
      error: () => this.loadError.set(true),
    });
  }
}
