import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHugoDeploymentHint } from './page-hugo-deployment-hint';

/** A way of publishing a page, rendered as a local sub tab of the publish tab. */
interface PublishVariant {
  id: string;
  label: string;
}

/**
 * "Publish" tab of the pages view: one sub tab per publish variant (currently
 * only hugo). The sub tabs are plain local state in the same visual style as
 * the view's tab navigation - deliberately not router children, so the url
 * stays /services/pages/:id/publish.
 */
@Component({
  selector: 'blcks-page-publish',
  imports: [PageHugoDeploymentHint],
  template: `
    <div class="page">
      @if (loadError()) {
        <div class="alert alert-danger" role="alert">{{ t().pages.publish.errorText }}</div>
      } @else {
        <nav class="nav nav-underline tab-nav">
          @for (variant of variants; track variant.id) {
            <button
              type="button"
              class="nav-link"
              [class.active]="activeVariant() === variant.id"
              (click)="activeVariant.set(variant.id)"
            >
              {{ variant.label }}
            </button>
          }
        </nav>

        @switch (activeVariant()) {
          @case ('hugo') {
            <blcks-page-hugo-deployment-hint [page]="page()" />
          }
        }
      }
    </div>
  `,
})
export class PagePublish {
  protected readonly t = inject(Translations).messages;

  private readonly pagesService = inject(PagesControllerService);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly variants: PublishVariant[] = [{ id: 'hugo', label: 'Hugo' }];
  protected readonly activeVariant = signal(this.variants[0].id);

  protected readonly page = signal<PageResponse | null>(null);
  protected readonly loadError = signal(false);

  constructor() {
    this.pagesService.getPage(this.id).subscribe({
      next: (page) => this.page.set(page),
      error: () => this.loadError.set(true),
    });
  }
}
