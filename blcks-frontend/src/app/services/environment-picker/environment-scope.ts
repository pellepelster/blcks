import { Component, computed, inject, input, output } from '@angular/core';

import { HelpContext } from '../../help/help-context';
import { Translations } from '../../i18n';
import { ServiceEnvironmentChoice } from '../service-environments';
import { EnvironmentPicker } from './environment-picker';

/**
 * The environment a tab is scoped to, rendered: the control row with the {@link EnvironmentPicker},
 * or the sentence that says the service is deployed nowhere, and the tab's own content below.
 *
 * Every environment-dependent tab renders this and holds a {@link ServiceEnvironmentChoice}, so the
 * three states are decided in one place rather than by each tab:
 *
 * | The choice says | The reader sees |
 * | --------------- | --------------- |
 * | deployed nowhere | [notDeployedText], and the content only where [keepsContent] says so |
 * | the host named the environment | the content alone; a deployment runs in one and says which |
 * | otherwise | the picker, then the content of the picked environment |
 *
 * The picker is rendered for a single environment too, because a reading that does not name its
 * environment is one the reader has to guess the origin of.
 *
 * A tab with a second control of its own, the metrics window, projects it into the same row with
 * `scopeControls`; see the control row rule in `doc/architecture/FRONTEND.md`.
 *
 * The "deployed nowhere" sentence is where a reader most needs to know what a deployment is, so
 * it carries the link that opens the help drawer, on a page that declared help.
 */
@Component({
  selector: 'blcks-environment-scope',
  imports: [EnvironmentPicker],
  template: `
    @if (choice().none()) {
      <p class="text-muted" [class.mb-0]="!keepsContent()">
        {{ notDeployedText() }}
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

  /** The state this renders; the tab holds it and reads which environment was chosen. */
  readonly choice = input.required<ServiceEnvironmentChoice>();

  /** What the reader is told when the service is deployed nowhere, in the tab's own words. */
  readonly notDeployedText = input.required<string>();

  /**
   * Whether the tab has a control of its own beside the picker. The row would otherwise take its
   * margin while holding nothing, on a deployment's view where there is no picker.
   */
  readonly hasControls = input(false);

  /**
   * Whether the content still stands when the service is deployed nowhere, with the sentence above
   * it rather than in its place. For a tab that holds something either way: the exports a service
   * took before it was undeployed, and the service's own activity log entries.
   */
  readonly keepsContent = input(false);

  /** The environment the reader moved to. The choice is already updated when this is emitted. */
  readonly environmentChange = output<string>();

  /** No row for a host that named its environment and has no control of its own to put in it. */
  protected readonly showsRow = computed(
    () => (this.choice().picks() && this.choice().picked() !== null) || this.hasControls(),
  );

  protected readonly showsContent = computed(() => !this.choice().none() || this.keepsContent());

  protected pick(environmentId: string): void {
    this.choice().picked.set(environmentId);
    this.environmentChange.emit(environmentId);
  }
}
