import { computed, Signal, signal, WritableSignal } from '@angular/core';

export interface StepNav {
  readonly index: WritableSignal<number>;
  readonly isFirst: Signal<boolean>;
  readonly isLast: Signal<boolean>;
  previous(): void;
  next(): void;
}

export function stepNav(count: number | Signal<number>): StepNav {
  const total = typeof count === 'number' ? () => count : count;
  const index = signal(0);
  return {
    index,
    isFirst: computed(() => index() === 0),
    isLast: computed(() => index() === total() - 1),
    previous: () => {
      if (index() > 0) {
        index.update((i) => i - 1);
      }
    },
    next: () => {
      if (index() < total() - 1) {
        index.update((i) => i + 1);
      }
    },
  };
}
