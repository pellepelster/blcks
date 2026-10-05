import { computed, Signal, signal } from '@angular/core';
import { EMPTY, merge, Observable, of, Subject, timer } from 'rxjs';

import { feed, LoadTarget } from '../load';

export interface PageEnvelope<T> {
  readonly items: T[];
  readonly total: number;
  readonly page: number;
  readonly pageSize: number;
}

export const WHOLE_LIST_PAGE_SIZE = 200;

export interface PagedListOptions {
  readonly pageSize?: number;
  readonly pollMs?: number;
  readonly autoRead?: boolean;
}

export interface PagedList<T> {
  readonly loading: Signal<boolean>;
  readonly error: Signal<boolean>;
  readonly items: Signal<T[]>;
  readonly total: Signal<number>;
  readonly page: Signal<number>;
  readonly pageSize: Signal<number>;
  goTo(page: number): void;
  refresh(): void;
  reset(): void;
}

export function pagedList<T>(
  read: (page: number, pageSize: number | undefined) => Observable<PageEnvelope<T>>,
  options: PagedListOptions = {},
): PagedList<T> {
  const page = signal(0);
  const target: LoadTarget<PageEnvelope<T>> = {
    loading: signal(true),
    error: signal(false),
    value: signal<PageEnvelope<T>>({
      items: [],
      total: 0,
      page: 0,
      pageSize: options.pageSize ?? 0,
    }),
  };

  const reload = new Subject<void>();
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
