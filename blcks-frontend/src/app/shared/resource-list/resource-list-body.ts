import { Component, computed, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * The loading, error, empty and table skeleton every resource list renders, without page chrome.
 * Not exported from the barrel: a consumer uses one of the shells built on it,
 * {@link ResourceListPage} for a routed page and {@link ResourceListSection} for an embedded list.
 *
 * - default - the `<thead>` and `<tbody>` inside the shared `.card > table`
 * - `[footer]` - below the table, in the loaded non-empty state alone
 */
@Component({
  selector: 'blcks-resource-list-body',
  templateUrl: './resource-list-body.html',
})
export class ResourceListBody {
  protected readonly t = inject(Translations).messages;

  readonly loading = input(false);
  readonly error = input(false);
  readonly empty = input(false);
  // Left optional and resolved through a computed: an `input(default)` evaluates its
  // default once per instance, so a translated default would never follow a locale
  // change.
  readonly errorText = input<string>();
  readonly emptyText = input<string>();

  protected readonly errorMessage = computed(
    () => this.errorText() ?? this.t().common.list.errorText,
  );
  protected readonly emptyMessage = computed(
    () => this.emptyText() ?? this.t().common.list.emptyText,
  );
}
