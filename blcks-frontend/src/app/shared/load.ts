import { Signal, signal, WritableSignal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, EMPTY, map, merge, Observable, of, switchMap, timer } from 'rxjs';

export const STATUS_POLL_MS = 10_000;

export interface LoadTarget<T> {
  readonly loading: WritableSignal<boolean>;
  readonly error: WritableSignal<boolean>;
  readonly value: WritableSignal<T>;
}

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

export function poll<T>(
  sourceFactory: () => Observable<T>,
  intervalMs: number,
  target: LoadTarget<T>,
  refresh: Observable<unknown> = EMPTY,
): void {
  feed(sourceFactory, merge(of(0), timer(intervalMs, intervalMs), refresh), target);
}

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

export function polled<T>(
  sourceFactory: () => Observable<T>,
  initial: T,
  intervalMs: number = STATUS_POLL_MS,
): LoadTarget<T> {
  const target: LoadTarget<T> = {
    loading: signal(true),
    error: signal(false),
    value: signal(initial),
  };
  poll(sourceFactory, intervalMs, target);
  return target;
}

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
