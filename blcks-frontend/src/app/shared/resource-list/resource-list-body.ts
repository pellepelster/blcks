import { Component, computed, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

/**
 * The loading / error / empty / table skeleton every resource list renders, without
 * any page chrome. Deliberately not exported from the barrel: consumers use one of
 * the shells built on it - {@link ResourceListPage} for a routed page,
 * {@link ResourceListSection} for a list embedded in another view.
 *
 * - default - the `<thead>`/`<tbody>` rendered inside the shared `.card > table`
 * - `[footer]` - below the table, only in the loaded non-empty state (e.g. a paginator)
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
