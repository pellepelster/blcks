import { HttpClient } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { UserSettings } from './module-settings';
import { SettingsForm } from './settings-form';

/** What everybody who is logged in can change for themselves, one form for each module. */
@Component({
  selector: 'blcks-own-settings',
  imports: [SettingsForm],
  template: `
    @if (failed()) {
      <div class="alert alert-danger" role="alert">Your settings could not be loaded.</div>
      <button type="button" class="btn btn-primary" (click)="load()">Try again</button>
    }
    @for (described of modules(); track described.id) {
      <h2 class="h5">{{ described.name }}</h2>
      <blcks-settings-form [module]="described" />
    } @empty {
      @if (modules()) {
        <p class="text-muted">There is nothing to set yet.</p>
      }
    }
  `,
})
export class OwnSettings {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  /** Undefined until they are loaded. */
  protected readonly modules = signal<UserSettings[] | undefined>(undefined);
  protected readonly failed = signal(false);

  constructor() {
    this.load();
  }

  protected load(): void {
    this.failed.set(false);
    this.http
      .get<UserSettings[]>('/v1/settings')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (modules) => this.modules.set(modules),
        error: () => this.failed.set(true),
      });
  }
}
