import { computed, DestroyRef, effect, inject, Injectable, signal } from '@angular/core';
import { Title } from '@angular/platform-browser';
import {
  type ActivatedRouteSnapshot,
  type RouterStateSnapshot,
  TitleStrategy,
} from '@angular/router';

import { Translations } from '../../i18n';

/** The product name, which ends every browser tab title and is the whole title of the landing page. */
export const PRODUCT_NAME = 'Solidblocks';

/** What a route is called, read from the catalog of the current locale. */
export type PageTitleFn = (translations: Translations) => string;

/** The route `data` key {@link PageTitleStrategy} reads; set it with {@link pageTitle}. */
export const PAGE_TITLE_KEY = 'pageTitle';

/** Route `data` that names the page: `{ path: 'cli', data: pageTitle((t) => t.messages().cli.title) }`. */
export function pageTitle(title: PageTitleFn): Record<string, PageTitleFn> {
  return { [PAGE_TITLE_KEY]: title };
}

/**
 * The title of the browser tab: "<page> - Solidblocks", or the product name alone.
 *
 * The page is the title of the entity a view shows, once it has loaded ({@link usePageTitle}), and
 * the title of the route before that and everywhere else ({@link PageTitleStrategy}). Both are
 * read from signals of the catalog, so a switch of the locale renames the tab at once.
 */
@Injectable({ providedIn: 'root' })
export class PageTitle {
  private readonly translations = inject(Translations);
  private readonly title = inject(Title);

  private readonly route = signal<PageTitleFn | null>(null);
  /** The view that set the entity title; only that view clears it. */
  private readonly entity = signal<{ owner: object; text: string } | null>(null);

  /** The text of the browser tab. */
  readonly text = computed(() => {
    const route = this.route();
    const page = this.entity()?.text || (route ? route(this.translations) : '');
    return page ? `${page} - ${PRODUCT_NAME}` : PRODUCT_NAME;
  });

  constructor() {
    effect(() => this.title.setTitle(this.text()));
  }

  /** The title of the route the router has settled on, or null for a route that names none. */
  setRoute(title: PageTitleFn | null): void {
    this.route.set(title);
  }

  /** The title of the entity that [owner] shows; empty while it is loading. */
  setEntity(owner: object, text: string): void {
    this.entity.set({ owner, text });
  }

  /** Drops the entity title, when [owner] is the view that set it. */
  clearEntity(owner: object): void {
    if (this.entity()?.owner === owner) {
      this.entity.set(null);
    }
  }
}

/**
 * Names the page after the route: the `pageTitle` of the deepest route that has one. A tab of an
 * entity view names no title of its own, so the view's title stands while its tabs change.
 */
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

/**
 * Names the browser tab after the entity the calling view shows - "Server web-1 - Solidblocks" -
 * for as long as the view is open. Call it in the constructor; an empty [title] (still loading)
 * leaves the route's title in place.
 */
export function usePageTitle(title: () => string): void {
  const pageTitle = inject(PageTitle);
  const owner = {};
  effect(() => pageTitle.setEntity(owner, title()));
  inject(DestroyRef).onDestroy(() => pageTitle.clearEntity(owner));
}
