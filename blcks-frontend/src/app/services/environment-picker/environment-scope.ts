import { Component, computed, inject, input, output } from '@angular/core';

import { HelpContext } from '../../help/help-context';
import { Translations } from '../../i18n';
import { ServiceEnvironmentChoice } from '../service-environments';
import { EnvironmentPicker } from './environment-picker';

@Component({
  selector: 'blcks-environment-scope',
  imports: [EnvironmentPicker],
  template: `
    @if (choice().none()) {
      <p class="text-muted" [class.mb-0]="!keepsContent()">
        {{ t().common.notDeployedAnywhere }}
        @if (help.available()) {
          <button
            type="button"
            class="btn btn-link btn-sm p-0 align-baseline"
            (click)="help.show()"
            data-help-link
          >
            {{ t().common.help.open }}
          </button>
        }
      </p>
    } @else if (showsRow()) {
      <div class="d-flex flex-wrap align-items-center gap-3 mb-3">
        @if (choice().picks() && choice().picked(); as environmentId) {
          <blcks-environment-picker
            [choices]="choice().environments()"
            [selected]="environmentId"
            (selectedChange)="pick($event)"
          />
        }
        <ng-content select="[scopeControls]" />
      </div>
    }
    @if (showsContent()) {
      <ng-content />
    }
  `,
})
export class EnvironmentScope {
  protected readonly t = inject(Translations).messages;
  protected readonly help = inject(HelpContext);

  readonly choice = input.required<ServiceEnvironmentChoice>();

  readonly hasControls = input(false);

  readonly keepsContent = input(false);

  readonly environmentChange = output<string>();

  protected readonly showsRow = computed(
    () => (this.choice().picks() && this.choice().picked() !== null) || this.hasControls(),
  );

  protected readonly showsContent = computed(() => !this.choice().none() || this.keepsContent());

  protected pick(environmentId: string): void {
    this.choice().picked.set(environmentId);
    this.environmentChange.emit(environmentId);
  }
}
