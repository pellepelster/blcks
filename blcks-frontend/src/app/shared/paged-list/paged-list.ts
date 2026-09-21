import { computed, Signal, signal } from '@angular/core';
import { EMPTY, merge, Observable, of, Subject, timer } from 'rxjs';

import { feed, LoadTarget } from '../load';

/**
 * The shape every paginated endpoint answers: one window of entries, and how many entries the
 * whole list holds. Structural, so it accepts each generated `PagedResponse…` type without naming
 * them one by one, and the deployment log's page, which carries the same four fields plus its own
 * time window.
 */
export interface PageEnvelope<T> {
  readonly items: T[];
  readonly total: number;
  readonly page: number;
  readonly pageSize: number;
}

/**
 * The largest page the backend serves for a list with no bound of its own (`Paging.MAX_PAGE_SIZE`
 * in the controller). Ask for it where a reader needs the whole list rather than a window of it: a
 * picker whose options are all of one kind, or a lookup that maps every row. A tenant past this
 * many rows gets the first page, so use it only where that is understood.
 */
export const WHOLE_LIST_PAGE_SIZE = 200;

/** How a paged list is read. */
export interface PagedListOptions {
  /** How many entries to ask for. Left out, the endpoint's own default is used. */
  readonly pageSize?: number;
  /**
   * Re-read the current page every this many milliseconds, for a list that grows while it is
   * open, such as a log. Left out, a page is read once and then only on demand.
   */
  readonly pollMs?: number;
  /**
   * Read the first page as soon as the list is built, which is the default. Set it false for a
   * component whose request reads an `input()`: an input is bound after the constructor runs, so
   * a read that names one would ask before it is set. Such a component calls [PagedList.refresh]
   * from `ngOnInit`, where the inputs are in - or, with [pollMs], lets the poll's first tick do
   * it, because a timer emission already lands after the binding pass.
   */
  readonly autoRead?: boolean;
}

/** A paged list, as a view reads it. */
export interface PagedList<T> {
  readonly loading: Signal<boolean>;
  readonly error: Signal<boolean>;
  /** The items of the page now shown. */
  readonly items: Signal<T[]>;
  /** How many entries match, across every page. */
  readonly total: Signal<number>;
  /** The 0-based page now shown. */
  readonly page: Signal<number>;
  /** How many entries a page holds, as the answer reports it. */
  readonly pageSize: Signal<number>;
  /** Shows another page and reads it at once. Bind this to the paginator. */
  goTo(page: number): void;
  /** Reads the page now shown again, for a refresh button. */
  refresh(): void;
  /**
   * Goes back to the first page and reads it at once. Call this when a filter changes: the page
   * a reader was on says nothing about a different list, and page 4 of a shorter one is empty.
   */
  reset(): void;
}

/**
 * Drives one paginated list: which page is shown, the answer for it, and the loading and error
 * flags, so a view declares a paged list in one statement instead of two signals, a subject and a
 * poll call.
 *
 * `read` is given the page and the page size to ask for. Its answer replaces the page shown, so
 * `items`, `total` and `pageSize` always describe the same answer and a paginator never mixes
 * one page's rows with another's count.
 *
 * Call it in an injection context; the reads stop on destroy.
 */
export function pagedList<T>(
  read: (page: number, pageSize: number | undefined) => Observable<PageEnvelope<T>>,
  options: PagedListOptions = {},
): PagedList<T> {
  const page = signal(0);
  const target: LoadTarget<PageEnvelope<T>> = {
    loading: signal(true),
    error: signal(false),
    // An empty first page rather than a null: a view renders the table before the first answer,
    // and a paginator on a total of 0 reads as one empty page.
    value: signal<PageEnvelope<T>>({
      items: [],
      total: 0,
      page: 0,
      pageSize: options.pageSize ?? 0,
    }),
  };

  // A page change, a refresh and a reset all ask for the read now rather than on the next tick.
  const reload = new Subject<void>();
  // Synchronous where it reads at once, so a page lands in the same task the component was built
  // in, the way a one-shot `load` does. A list that waits for its inputs reads on the poll's
  // first tick instead, which is the turn of the event loop the binding pass needs.
  const first =
    options.autoRead === false
      ? options.pollMs !== undefined
        ? timer(0, options.pollMs)
        : EMPTY
      : options.pollMs !== undefined
        ? merge(of(undefined), timer(options.pollMs, options.pollMs))
        : of(undefined);
  const trigger = merge(first, reload);

  feed(() => read(page(), options.pageSize), trigger, target);

  return {
    loading: target.loading,
    error: target.error,
    items: computed(() => target.value().items),
    total: computed(() => target.value().total),
    page,
    pageSize: computed(() => target.value().pageSize),
    goTo(next: number): void {
      if (next !== page()) {
        page.set(next);
        reload.next();
      }
    },
    refresh(): void {
      reload.next();
    },
    reset(): void {
      page.set(0);
      reload.next();
    },
  };
}
