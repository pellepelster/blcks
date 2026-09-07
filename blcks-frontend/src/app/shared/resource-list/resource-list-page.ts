import { Component, input } from '@angular/core';

import { PageHeader } from '../../page-header/page-header';
import { ResourceListBody } from './resource-list-body';

/**
 * The shell of a resource list page: the `.page` wrapper, a {@link PageHeader} and the shared
 * {@link ResourceListBody} skeleton. Projected content fills what differs per list:
 *
 * - `[pageAction]` - the header's right-aligned action
 * - `[footer]` - below the table, in the loaded non-empty state alone
 * - default - the `<thead>` and `<tbody>` inside the shared `.card > table`
 */
@Component({
  selector: 'blcks-resource-list-page',
  imports: [PageHeader, ResourceListBody],
  templateUrl: './resource-list-page.html',
})
export class ResourceListPage {
  readonly title = input.required<string>();
  readonly subtitle = input('');
  readonly loading = input(false);
  readonly error = input(false);
  readonly empty = input(false);
  readonly errorText = input<string>();
  readonly emptyText = input<string>();
  /** Let the page span the full viewport width, for tables with long free text columns. */
  readonly fullWidth = input(false);
}
