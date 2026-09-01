import { Signal, signal, WritableSignal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, EMPTY, map, merge, Observable, of, switchMap, timer } from 'rxjs';

export interface LoadTarget<T> {
  readonly loading: WritableSignal<boolean>;
  readonly error: WritableSignal<boolean>;
  readonly value: WritableSignal<T>;
}

/**
 * Runs a one-shot request into the given signals: flips `loading` on, then stores
 * the value and clears `error` on success, or sets `error` on failure. `onSuccess`
 * runs after the value lands (e.g. to chain a follow-up load). Used by the list
 * pages and simple loaders to replace the copy-pasted subscribe boilerplate.
 */
export function load<T>(
  source: Observable<T>,
  target: LoadTarget<T>,
  onSuccess?: (value: T) => void,
): void {
  target.loading.set(true);
  source.subscribe({
    next: (value) => {
      target.value.set(value);
      target.error.set(false);
      target.loading.set(false);
      onSuccess?.(value);
    },
    error: () => {
      target.error.set(true);
      target.loading.set(false);
    },
  });
}

/**
 * Like {@link load}, but re-fetches every `intervalMs`: `loading` only covers the
 * initial fetch, later ticks update `value` silently. A failed tick sets `error`
 * and polling continues, so the next success clears it again. Must be called in an
 * injection context (e.g. a component constructor); polling stops on destroy.
 *
 * An emission on `refresh` fetches right away, for input the next tick should not
 * make the user wait for - a page change. A fetch still in flight is dropped for it.
 */
export function poll<T>(
  sourceFactory: () => Observable<T>,
  intervalMs: number,
  target: LoadTarget<T>,
  refresh: Observable<unknown> = EMPTY,
): void {
  target.loading.set(true);
  merge(timer(0, intervalMs), refresh)
    .pipe(
      switchMap(() =>
        sourceFactory().pipe(
          map((value) => ({ ok: true as const, value })),
          catchError(() => of({ ok: false as const })),
        ),
      ),
      takeUntilDestroyed(),
    )
    .subscribe((result) => {
      if (result.ok) {
        target.value.set(result.value);
        target.error.set(false);
      } else {
        target.error.set(true);
      }
      target.loading.set(false);
    });
}

/**
 * Runs a request again for every value [key] takes, and stores only the newest answer:
 * `switchMap` drops the one before it, so a user who changes the value twice sees what the
 * second change asked for whatever order the two responses arrive in. A null or undefined
 * key asks nothing - the page has not chosen yet.
 *
 * This is what {@link load} cannot do: it has no cancellation, so a caller that re-runs it
 * on a click or a select can land an older answer on top of a newer one. Must be called in
 * an injection context; the requests stop on destroy.
 */
export function loadOn<K, T>(
  key: Signal<K>,
  sourceFactory: (key: NonNullable<K>) => Observable<T>,
  target: LoadTarget<T>,
): void {
  toObservable(key)
    .pipe(
      switchMap((value) => {
        if (value === null || value === undefined) {
          return EMPTY;
        }
        target.loading.set(true);
        return sourceFactory(value as NonNullable<K>).pipe(
          map((result) => ({ ok: true as const, value: result })),
          catchError(() => of({ ok: false as const })),
        );
      }),
      takeUntilDestroyed(),
    )
    .subscribe((result) => {
      if (result.ok) {
        target.value.set(result.value);
        target.error.set(false);
      } else {
        target.error.set(true);
      }
      target.loading.set(false);
    });
}

/**
 * Creates the {@link LoadTarget} signals for a one-shot request and starts it, so a
 * component declares a loaded value in one line instead of three signals plus a
 * {@link load} call. Templates read `x.loading()`, `x.error()` and `x.value()`.
 */
export function loaded<T>(
  source: Observable<T>,
  initial: T,
  onSuccess?: (value: T) => void,
): LoadTarget<T> {
  const target: LoadTarget<T> = {
    loading: signal(true),
    error: signal(false),
    value: signal(initial),
  };
  load(source, target, onSuccess);
  return target;
}
