import { computed, Signal, signal, WritableSignal } from '@angular/core';

/** Reactive step index for a wizard, with first/last guards and basic movers. */
export interface StepNav {
  readonly index: WritableSignal<number>;
  readonly isFirst: Signal<boolean>;
  readonly isLast: Signal<boolean>;
  previous(): void;
  next(): void;
}

/**
 * Shared step-navigation state for the wizards. `count` may be a constant (fixed
 * step list) or a signal (config-driven wizards whose step count depends on the
 * selected type). Components keep any guarded/validated navigation of their own and
 * drive `index` directly for it.
 */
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
