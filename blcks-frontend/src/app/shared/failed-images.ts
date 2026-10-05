import { signal } from '@angular/core';

export class FailedImages {
  private readonly failed = signal<ReadonlySet<string>>(new Set());

  has(key: string): boolean {
    return this.failed().has(key);
  }

  add(key: string): void {
    this.failed.update((keys) => new Set(keys).add(key));
  }
}
