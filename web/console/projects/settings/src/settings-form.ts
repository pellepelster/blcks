import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, input, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ApiError, apiErrors } from '@blcks/errors';
import { Observable } from 'rxjs';

import {
  ModuleConfiguration,
  Setting,
  SettingValue,
  SettingValues,
  UserSettings,
} from './module-settings';

/** The configuration of a module, or the settings that the user has for it. The form only depends on what the module describes. */
@Component({
  selector: 'blcks-settings-form',
  templateUrl: './settings-form.html',
  styleUrl: './settings-form.css',
})
export class SettingsForm implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  readonly module = input.required<ModuleConfiguration | UserSettings>();
  /** Turns the whole module on or off. A user can not do this. */
  protected readonly offSwitch = computed(() => {
    const module = this.module();
    return 'enabled' in module ? module.enabled : null;
  });

  /** Undefined until they are loaded. */
  protected readonly stored = signal<SettingValues | undefined>(undefined);
  /** What the user changed, but did not save yet. */
  protected readonly changes = signal<Record<string, SettingValue>>({});
  protected readonly busy = signal(false);
  protected readonly saved = signal(false);
  protected readonly problems = signal<ApiError[]>([]);
  /** Those that do not belong to a visible setting. */
  protected readonly otherProblems = computed(() => {
    const names = this.shown().map((setting) => setting.name);
    return this.problems().filter(({ field }) => field === undefined || !names.includes(field));
  });
  /** Undefined until this is known. Also true for a module that can not be turned off (MODULE-8). */
  readonly enabled = computed(() => {
    const enabled = this.offSwitch();
    const stored = this.stored();
    return stored && (!enabled || stored.values[enabled.name] === true);
  });
  /** Only the switch while the module is off, until the user turns it on to fill in the others. */
  protected readonly shown = computed(() => {
    const [enabled, { settings }] = [this.offSwitch(), this.module()];
    if (!enabled) {
      return settings;
    }
    return this.enabled() || this.changes()[enabled.name] === true
      ? [enabled, ...settings]
      : [enabled];
  });
  protected readonly changed = computed(() => Object.keys(this.changes()).length > 0);

  private readonly url = computed(() => {
    const module = this.module();
    return `/v1/${module.path}/${'enabled' in module ? 'admin/configuration' : 'settings'}`;
  });

  ngOnInit(): void {
    this.load();
  }

  protected load(): void {
    this.request(this.http.get<SettingValues>(this.url()), () => {});
  }

  protected save(event: Event): void {
    event.preventDefault();
    if (this.busy() || !this.changed()) {
      return;
    }
    const values = this.changes();
    this.request(this.http.put<SettingValues>(this.url(), { values }), () => {
      this.changes.set({});
      this.saved.set(true);
    });
  }

  protected inputId(setting: Setting): string {
    return `blcks-setting-${this.module().id}-${setting.name}`;
  }

  protected value(setting: Setting): SettingValue {
    return this.changes()[setting.name] ?? this.stored()?.values[setting.name] ?? '';
  }

  protected isSecret(setting: Setting): boolean {
    return setting.type === 'text' && setting.secret;
  }

  protected problemsOf(setting: Setting): ApiError[] {
    return this.problems().filter(({ field }) => field === setting.name);
  }

  protected isInvalid(setting: Setting): boolean {
    return this.problemsOf(setting).some(({ severity }) => severity === 'error');
  }

  protected describedBy(setting: Setting): string {
    const id = this.inputId(setting);
    return this.problemsOf(setting).length > 0 ? `${id}-problems ${id}-help` : `${id}-help`;
  }

  /** What the empty field of a secret means. */
  protected secretState(setting: Setting): string {
    if (this.changes()[setting.name] === '') {
      return 'Removed when you save';
    }
    return this.stored()?.secrets[setting.name] ? 'Set, but never shown' : 'Not set';
  }

  protected canRemove(setting: Setting): boolean {
    return !!this.stored()?.secrets[setting.name] && this.changes()[setting.name] !== '';
  }

  protected change(setting: Setting, value: SettingValue): void {
    this.saved.set(false);
    const changes = { ...this.changes(), [setting.name]: value };
    // The empty field of a secret means that it stays, only the button removes it.
    const same = this.isSecret(setting)
      ? value === ''
      : value === this.stored()?.values[setting.name];
    if (setting === this.offSwitch() && same && value === false) {
      // The others are not shown anymore, so they must not be saved.
      this.changes.set({});
      return;
    }
    if (same) {
      delete changes[setting.name];
    }
    this.changes.set(changes);
  }

  protected remove(setting: Setting): void {
    this.saved.set(false);
    this.changes.update((changes) => ({ ...changes, [setting.name]: '' }));
  }

  /** Shows what was saved, and keeps the changes, so that they can be saved again. */
  private reload(): void {
    this.http
      .get<SettingValues>(this.url())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (values) => this.stored.set(values), error: () => {} });
  }

  private request(request: Observable<SettingValues>, done: () => void): void {
    this.busy.set(true);
    this.problems.set([]);
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (values) => {
        this.busy.set(false);
        this.stored.set(values);
        // Warnings, which do not prevent that the values are saved (API-6).
        this.problems.set(values.errors ?? []);
        done();
      },
      error: (error: HttpErrorResponse) => {
        this.busy.set(false);
        this.problems.set(apiErrors(error));
        if (error.status === 504) {
          this.reload();
        }
      },
    });
  }
}
