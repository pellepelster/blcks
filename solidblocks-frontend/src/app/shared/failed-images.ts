import { signal } from '@angular/core';

/**
 * Tracks keys (e.g. provider or service types) whose logo failed to load, so a
 * template can fall back to a placeholder. Backed by a signal for change detection:
 * bind `(error)="logos.add(key)"` and gate the `<img>` on `!logos.has(key)`.
 */
export class FailedImages {
  private readonly failed = signal<ReadonlySet<string>>(new Set());

  has(key: string): boolean {
    return this.failed().has(key);
  }

  add(key: string): void {
    this.failed.update((keys) => new Set(keys).add(key));
  }
}
