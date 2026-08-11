import { Component, input } from '@angular/core';

import { PageHeader } from '../../page-header/page-header';

/**
 * Shell for a resource list page: the `.page` wrapper, a {@link PageHeader} and the
 * shared loading / error / empty / table skeleton. Projected content fills the parts
 * that differ per list:
 *
 * - `[pageAction]` — the header's right-aligned action (e.g. a "+ Add" button)
 * - `[banner]` — an alert slot between header and content (e.g. delete errors)
 * - `[footer]` — below the table, only in the loaded non-empty state (e.g. a paginator)
 * - default — the `<thead>`/`<tbody>` rendered inside the shared `.card > table`
 */
@Component({
  selector: 'blcks-resource-list-page',
  imports: [PageHeader],
  templateUrl: './resource-list-page.html',
})
export class ResourceListPage {
  readonly title = input.required<string>();
  readonly subtitle = input('');
  readonly loading = input(false);
  readonly error = input(false);
  readonly empty = input(false);
  readonly errorText = input('Could not load data.');
  readonly emptyText = input('Nothing here yet.');
}
