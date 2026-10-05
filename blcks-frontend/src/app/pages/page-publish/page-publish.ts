import { Component, effect, inject, signal } from '@angular/core';

import { PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { injectServiceStore } from '../../services/service-store';
import { pageEnvironments } from '../page-environments';
import { PageHugoDeploymentHint } from './page-hugo-deployment-hint';

interface PublishVariant {
  id: string;
  label: string;
}

@Component({
  selector: 'blcks-page-publish',
  imports: [PageHugoDeploymentHint, EnvironmentScope],
  template: `
    <div class="page page-full">
      @if (store.view.loading()) {
        <p class="text-muted">{{ t().common.loading }}</p>
      } @else if (store.view.error()) {
        <div class="alert alert-danger" role="alert">{{ t().pages.view.errorText }}</div>
      } @else {
        <blcks-environment-scope [choice]="choice">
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
              <blcks-page-hugo-deployment-hint
                [page]="page()"
                [environmentId]="choice.selected() ?? ''"
              />
            }
          }
        </blcks-environment-scope>
      }
    </div>
  `,
})
export class PagePublish {
  protected readonly t = inject(Translations).messages;

  protected readonly variants: PublishVariant[] = [{ id: 'hugo', label: 'Hugo' }];
  protected readonly activeVariant = signal(this.variants[0].id);

  protected readonly store = injectServiceStore<PageResponse>();
  protected readonly page = this.store.service;

  protected readonly choice = new ServiceEnvironmentChoice();

  constructor() {
    effect(() => this.choice.set(pageEnvironments(this.page())));
  }
}
