import { Component, computed, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';
import { FieldControl } from '../field-control';
import { FieldShell } from '../field-shell/field-shell';
import {
  barSegments,
  formatDuration,
  localTimes,
  moveStart,
  type TimeWindowLimits,
  type TimeWindowValue,
} from './time-window';

const EMPTY: TimeWindowValue = { start: '', end: '' };

@Component({
  selector: 'blcks-time-window-select',
  imports: [FieldShell],
  templateUrl: './time-window-select.html',
})
export class TimeWindowSelect extends FieldControl<TimeWindowValue | null> {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly limits = input<TimeWindowLimits | null>(null);
  readonly startField = input('start');
  readonly endField = input('end');

  protected readonly value = signal<TimeWindowValue>(EMPTY);

  protected readonly endId = `${this.id}-end`;

  protected readonly stepSeconds = computed(() => (this.limits()?.stepMinutes ?? 1) * 60);

  protected readonly segments = computed(() => barSegments(this.value()));

  protected readonly windowErrors = computed(() => {
    const fields = [this.field(), this.startField(), this.endField()];
    return this.errors().filter((error) => fields.includes(error.field));
  });

  protected readonly invalid = computed(
    () => this.windowErrors().length > 0 || this.controlError(),
  );

  protected readonly local = computed(() => {
    const local = localTimes(this.value());
    return local ? this.translations.format(this.t().common.timeWindow.local, { ...local }) : '';
  });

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
