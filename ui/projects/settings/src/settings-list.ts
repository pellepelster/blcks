import { HttpClient } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { ModuleSettings } from './module-settings';
import { SettingsForm } from './settings-form';

/** The settings of all modules, each with its own form. */
@Component({
  selector: 'blcks-settings-list',
  imports: [SettingsForm],
  template: `
    @if (failed()) {
      <div class="alert alert-danger" role="alert">The settings could not be loaded.</div>
      <button type="button" class="btn btn-primary" (click)="load()">Try again</button>
    }
    @for (module of modules(); track module.id) {
      <blcks-settings-form [module]="module" />
    } @empty {
      @if (modules()) {
        <p>No module has settings.</p>
      }
    }
  `,
})
export class SettingsList {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  /** Undefined until they are loaded. */
  protected readonly modules = signal<ModuleSettings[] | undefined>(undefined);
  protected readonly failed = signal(false);

  constructor() {
    this.load();
  }

  protected load(): void {
    this.failed.set(false);
    this.http
      .get<ModuleSettings[]>('/v1/settings')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (modules) => this.modules.set(modules),
        error: () => this.failed.set(true),
      });
  }
}
