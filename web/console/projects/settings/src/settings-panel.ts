import { HttpClient } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { ModuleConfiguration } from './module-settings';
import { SettingsForm } from './settings-form';

/** The configuration of a module. Shows nothing if it has none. */
@Component({
  selector: 'blcks-settings-panel',
  imports: [SettingsForm],
  template: `
    @if (failed()) {
      <div class="alert alert-danger" role="alert">The configuration could not be loaded.</div>
      <button type="button" class="btn btn-primary" (click)="load()">Try again</button>
    }
    <!-- A list, so that another module gets a new form. -->
    @for (described of shown(); track described.id) {
      <blcks-settings-form [module]="described" />
    }
  `,
})
export class SettingsPanel {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  /** The key of the module. */
  readonly module = input.required<string>();

  /** Undefined until they are loaded. */
  private readonly modules = signal<ModuleConfiguration[] | undefined>(undefined);
  protected readonly shown = computed(() =>
    (this.modules() ?? []).filter((described) => described.id === this.module()),
  );
  protected readonly failed = signal(false);
  /** Whether there is something to show. Undefined until this is known. */
  readonly hasContent = computed(() => {
    const known = this.failed() || this.modules() !== undefined;
    return known ? this.failed() || this.shown().length > 0 : undefined;
  });

  private readonly form = viewChild(SettingsForm);
  /** Whether the module is turned on. Undefined until this is known. */
  readonly enabled = computed(() => this.form()?.enabled());

  constructor() {
    this.load();
  }

  protected load(): void {
    this.failed.set(false);
    this.http
      .get<ModuleConfiguration[]>('/v1/admin/configuration')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (modules) => this.modules.set(modules),
        error: () => this.failed.set(true),
      });
  }
}
