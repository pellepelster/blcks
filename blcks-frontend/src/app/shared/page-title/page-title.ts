import { computed, DestroyRef, effect, inject, Injectable, signal } from '@angular/core';
import { Title } from '@angular/platform-browser';
import {
  type ActivatedRouteSnapshot,
  type RouterStateSnapshot,
  TitleStrategy,
} from '@angular/router';

import { Translations } from '../../i18n';

export const PRODUCT_NAME = 'Solidblocks';

export type PageTitleFn = (translations: Translations) => string;

export const PAGE_TITLE_KEY = 'pageTitle';

export function pageTitle(title: PageTitleFn): Record<string, PageTitleFn> {
  return { [PAGE_TITLE_KEY]: title };
}

@Injectable({ providedIn: 'root' })
export class PageTitle {
  private readonly translations = inject(Translations);
  private readonly title = inject(Title);

  private readonly route = signal<PageTitleFn | null>(null);
  private readonly entity = signal<{ owner: object; text: string } | null>(null);

  readonly text = computed(() => {
    const route = this.route();
    const page = this.entity()?.text || (route ? route(this.translations) : '');
    return page ? `${page} - ${PRODUCT_NAME}` : PRODUCT_NAME;
  });

  constructor() {
    effect(() => this.title.setTitle(this.text()));
  }

  setRoute(title: PageTitleFn | null): void {
    this.route.set(title);
  }

  setEntity(owner: object, text: string): void {
    this.entity.set({ owner, text });
  }

  clearEntity(owner: object): void {
    if (this.entity()?.owner === owner) {
      this.entity.set(null);
    }
  }
}

@Injectable({ providedIn: 'root' })
export class PageTitleStrategy extends TitleStrategy {
  private readonly pageTitle = inject(PageTitle);

  override updateTitle(snapshot: RouterStateSnapshot): void {
    this.pageTitle.setRoute(deepestTitle(snapshot.root));
  }
}

function deepestTitle(route: ActivatedRouteSnapshot): PageTitleFn | null {
  let title: PageTitleFn | null = null;
  for (let current: ActivatedRouteSnapshot | null = route; current; current = current.firstChild) {
    const own = current.routeConfig?.data?.[PAGE_TITLE_KEY] as PageTitleFn | undefined;
    title = own ?? title;
  }
  return title;
}

export function usePageTitle(title: () => string): void {
  const pageTitle = inject(PageTitle);
  const owner = {};
  effect(() => pageTitle.setEntity(owner, title()));
  inject(DestroyRef).onDestroy(() => pageTitle.clearEntity(owner));
}
