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
 * Like {@link load}, but re-fetches every `intervalMs`. `loading` covers the first fetch alone, and
 * a later tick updates `value` silently. A failed tick sets `error` and polling continues, so the
 * next success clears it. Call it in an injection context; polling stops on destroy.
 *
 * An emission on `refresh` fetches at once, for input the next tick should not make the user wait
 * for. A fetch still in flight is dropped for it.
 */
export function poll<T>(
  sourceFactory: () => Observable<T>,
  intervalMs: number,
  target: LoadTarget<T>,
  refresh: Observable<unknown> = EMPTY,
): void {
  feed(sourceFactory, merge(timer(0, intervalMs), refresh), target);
}

/**
 * Re-runs `sourceFactory` for every emission of `trigger` and stores the newest answer alone:
 * `switchMap` drops a request still in flight, so the answer that lands is the one the last
 * trigger asked for. A failed run sets `error` and the next success clears it, so a list that
 * recovers stops showing a stale message.
 *
 * The shared engine of {@link poll} and the paged lists. Call it in an injection context; the
 * subscription stops on destroy.
 */
export function feed<T>(
  sourceFactory: () => Observable<T>,
  trigger: Observable<unknown>,
  target: LoadTarget<T>,
): void {
  target.loading.set(true);
  trigger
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
 * Runs a request again for every value [key] takes and stores the newest answer alone: `switchMap`
 * drops the one before it, so a user who changes the value twice sees what the second change asked
 * for. A null or undefined key asks nothing.
 *
 * {@link load} cannot do this, because it has no cancellation and a caller that re-runs it can land
 * an older answer on a newer one. Call it in an injection context; the requests stop on destroy.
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
