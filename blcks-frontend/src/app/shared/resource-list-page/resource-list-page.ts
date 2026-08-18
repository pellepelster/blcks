import { Component, computed, inject, input } from '@angular/core';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';

/**
 * Shell for a resource list page: the `.page` wrapper, a {@link PageHeader} and the
 * shared loading / error / empty / table skeleton. Projected content fills the parts
 * that differ per list:
 *
 * - `[pageAction]` - the header's right-aligned action (e.g. a "+ Add" button)
 * - `[banner]` - an alert slot between header and content (e.g. delete errors)
 * - `[footer]` - below the table, only in the loaded non-empty state (e.g. a paginator)
 * - default - the `<thead>`/`<tbody>` rendered inside the shared `.card > table`
 */
@Component({
  selector: 'blcks-resource-list-page',
  imports: [PageHeader],
  templateUrl: './resource-list-page.html',
})
export class ResourceListPage {
  protected readonly t = inject(Translations).messages;

  readonly title = input.required<string>();
  readonly subtitle = input('');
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
