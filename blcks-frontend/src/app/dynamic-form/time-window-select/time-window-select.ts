import { Component, computed, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';
import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';
import {
  barSegments,
  crossesMidnight,
  durationMinutes,
  formatDuration,
  localTimes,
  moveStart,
  type TimeWindowLimits,
  type TimeWindowValue,
} from './time-window';

const EMPTY: TimeWindowValue = { start: '', end: '' };

/**
 * Picks a span of the day in UTC, such as a maintenance window: a start and an end time, a bar
 * from 00:00 to 24:00 that draws the span, and a line that says how long it is. An end before the
 * start crosses midnight; the bar then draws two stretches and the line says the window ends on
 * the next day.
 *
 * Moving the start moves the end with it, so the length stays inside the [limits] it was in. The
 * end is not corrected, only checked, so a typed time is never rewritten under the reader.
 *
 * The backend reports the two times as the fields [startField] and [endField]; their errors show
 * under the control together with the ones for [field].
 */
@Component({
  selector: 'blcks-time-window-select',
  imports: [FieldShell],
  templateUrl: './time-window-select.html',
})
export class TimeWindowSelect extends FieldControl<TimeWindowValue | null> {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** The bounds the window keeps; the step also sets the step of the time inputs. */
  readonly limits = input<TimeWindowLimits | null>(null);
  readonly startField = input('start');
  readonly endField = input('end');

  protected readonly value = signal<TimeWindowValue>(EMPTY);

  protected readonly endId = `${this.id}-end`;

  protected readonly stepSeconds = computed(() => (this.limits()?.stepMinutes ?? 1) * 60);

  protected readonly segments = computed(() => barSegments(this.value()));

  /** The errors of the window and of each of its two times. */
  protected readonly windowErrors = computed(() => {
    const fields = [this.field(), this.startField(), this.endField()];
    return this.errors().filter((error) => fields.includes(error.field));
  });

  protected readonly invalid = computed(
    () => this.windowErrors().length > 0 || this.controlError(),
  );

  /** `22:00 – 02:00 UTC · 4 h · ends the next day`; empty until both times are set. */
  protected readonly summary = computed(() => {
    const value = this.value();
    const duration = durationMinutes(value);
    if (duration === 0) {
      return '';
    }
    const words = this.t().common.timeWindow;
    const text = this.translations.format(words.summary, {
      start: value.start,
      end: value.end,
      duration: formatDuration(duration),
    });
    return crossesMidnight(value) ? `${text} · ${words.nextDay}` : text;
  });

  /** The window in the reader's own time zone; empty for a reader in UTC. */
  protected readonly local = computed(() => {
    const local = localTimes(this.value());
    return local ? this.translations.format(this.t().common.timeWindow.local, { ...local }) : '';
  });

  /** `Between 1 h and 8 h, in steps of 15 minutes.` */
  protected readonly limitsText = computed(() => {
    const limits = this.limits();
    return limits
      ? this.translations.format(this.t().common.timeWindow.limits, {
          min: formatDuration(limits.minMinutes),
          max: formatDuration(limits.maxMinutes),
          step: limits.stepMinutes,
        })
      : '';
  });

  protected onStart(event: Event): void {
    this.update(moveStart(this.value(), (event.target as HTMLInputElement).value));
  }

  protected onEnd(event: Event): void {
    this.update({ ...this.value(), end: (event.target as HTMLInputElement).value });
  }

  private update(value: TimeWindowValue): void {
    this.value.set(value);
    this.onChange(value);
  }

  override writeValue(value: TimeWindowValue | null): void {
    this.value.set(value ?? EMPTY);
  }
}
