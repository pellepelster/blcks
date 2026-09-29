import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';

import {
  EnvironmentMaintenanceWindowResponse,
  EnvironmentsControllerService,
  ErrorMessageResponse,
  MaintenanceWindowRequest,
  MaintenanceWindowResponse,
} from '../../api';
import { RecurrenceSelect } from '../../dynamic-form/recurrence-select/recurrence-select';
import {
  recurrenceValidator,
  type RecurrenceValue,
  weekdayName,
} from '../../dynamic-form/recurrence-select/recurrence';
import {
  crossesMidnight,
  timeWindowValidator,
  type TimeWindowValue,
} from '../../dynamic-form/time-window-select/time-window';
import { TimeWindowSelect } from '../../dynamic-form/time-window-select/time-window-select';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { loaded, LocalDateTimePipe, RequestState } from '../../shared';

/** What a new window starts as: Sunday night, a quiet time for most services. */
const NEW_WINDOW: { recurrence: RecurrenceValue; time: TimeWindowValue } = {
  recurrence: { recurrence: 'weekly', days: ['SUNDAY'], week: null, day: null },
  time: { start: '02:00', end: '04:00' },
};

/** The fields the form renders, so a field error of the backend is shown where it belongs. */
const INLINE_FIELDS = ['recurrence', 'days', 'week', 'day', 'start', 'end'];

/**
 * The "Maintenance window" tab of an environment's view: when blcks may disrupt the machines of
 * the environment, for example to reboot them into a new kernel. An environment has one window
 * or none; the tab shows it with the next time it opens, and edits, sets or removes it in place.
 *
 * The times are UTC, the way the backend stores them. The control shows them in the reader's own
 * time as a hint, and the next opening is shown in the reader's time.
 */
@Component({
  selector: 'blcks-environment-maintenance-window-tab',
  imports: [
    ReactiveFormsModule,
    RequestState,
    FormErrors,
    RecurrenceSelect,
    TimeWindowSelect,
    LocalDateTimePipe,
  ],
  templateUrl: './environment-maintenance-window-tab.html',
})
export class EnvironmentMaintenanceWindowTab {
  private readonly environmentsService = inject(EnvironmentsControllerService);
  private readonly translations = inject(Translations);

  protected readonly t = this.translations.messages;

  private readonly environmentId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly state = loaded<EnvironmentMaintenanceWindowResponse | null>(
    this.environmentsService.getEnvironmentMaintenanceWindow(this.environmentId),
    null,
  );

  protected readonly limits = computed(() => this.state.value()?.limits ?? null);

  protected readonly form = new FormGroup({
    recurrence: new FormControl<RecurrenceValue>(NEW_WINDOW.recurrence, {
      nonNullable: true,
      validators: [recurrenceValidator()],
    }),
    time: new FormControl<TimeWindowValue>(NEW_WINDOW.time, {
      nonNullable: true,
      validators: [timeWindowValidator(() => this.limits())],
    }),
  });

  protected readonly editing = signal(false);
  protected readonly submitting = signal(false);
  protected readonly removing = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);
  protected readonly inlineFields = INLINE_FIELDS;

  /** The window as one sentence, such as "Every Saturday and Sunday, 22:00 – 02:00 UTC". */
  protected readonly schedule = computed(() => {
    const window = this.state.value()?.window;
    return window ? this.describe(window) : '';
  });

  protected readonly endsNextDay = computed(() => {
    const window = this.state.value()?.window;
    return !!window && crossesMidnight(window);
  });

  protected edit(): void {
    const window = this.state.value()?.window;
    this.form.reset(window ? this.toForm(window) : NEW_WINDOW);
    this.errors.set([]);
    this.editing.set(true);
  }

  protected cancel(): void {
    this.errors.set([]);
    this.editing.set(false);
  }

  protected save(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.environmentsService
      .setEnvironmentMaintenanceWindow(this.environmentId, this.toRequest())
      .subscribe({
        next: (answer) => {
          this.state.value.set(answer);
          this.submitting.set(false);
          this.editing.set(false);
        },
        error: (error: HttpErrorResponse) => {
          this.errors.set(
            toErrorMessages(error, this.t().environments.view.maintenanceWindow.failed),
          );
          this.submitting.set(false);
        },
      });
  }

  protected remove(): void {
    this.removing.set(true);
    this.errors.set([]);

    this.environmentsService.removeEnvironmentMaintenanceWindow(this.environmentId).subscribe({
      // the delete answers 204; the limits stay what they were, only the window goes
      next: () => {
        this.state.value.update((state) =>
          state ? { ...state, window: undefined, next: undefined } : state,
        );
        this.removing.set(false);
      },
      error: (error: HttpErrorResponse) => {
        this.errors.set(
          toErrorMessages(error, this.t().environments.view.maintenanceWindow.removeFailed),
        );
        this.removing.set(false);
      },
    });
  }

  private toRequest(): MaintenanceWindowRequest {
    const { recurrence, time } = this.form.getRawValue();
    return {
      recurrence: recurrence.recurrence,
      days: recurrence.recurrence === 'weekly' ? recurrence.days : undefined,
      week: recurrence.recurrence === 'monthly' ? (recurrence.week ?? undefined) : undefined,
      day: recurrence.recurrence === 'monthly' ? (recurrence.day ?? undefined) : undefined,
      start: time.start,
      end: time.end,
    };
  }

  private toForm(window: MaintenanceWindowResponse) {
    return {
      recurrence: {
        recurrence: window.recurrence,
        days: window.days ?? [],
        week: window.week ?? null,
        day: window.day ?? null,
      },
      time: { start: window.start, end: window.end },
    };
  }

  private describe(window: MaintenanceWindowResponse): string {
    const words = this.t().environments.view.maintenanceWindow.schedule;
    const locale = this.translations.locale();
    const time = this.translations.format(words.time, { start: window.start, end: window.end });

    switch (window.recurrence) {
      case 'weekly': {
        const days = new Intl.ListFormat(locale, { type: 'conjunction' }).format(
          (window.days ?? []).map((day) => weekdayName(day, locale, 'long')),
        );
        return this.translations.format(words.weekly, { days, time });
      }
      case 'monthly':
        return this.translations.format(words.monthly, {
          week: window.week ? words.weeks[window.week] : '',
          day: window.day ? weekdayName(window.day, locale, 'long') : '',
          time,
        });
      default:
        return this.translations.format(words.daily, { time });
    }
  }
}
