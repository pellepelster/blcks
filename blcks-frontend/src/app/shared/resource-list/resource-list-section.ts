import { Component, input } from '@angular/core';

import { ResourceListBody } from './resource-list-body';

/**
 * The shell of a resource list embedded in another view, such as the home page's overviews: a
 * terminal-style hairline section head with title, subtitle and action, above the shared
 * {@link ResourceListBody} skeleton.
 *
 * The page counterpart is {@link ResourceListPage}, and both render the same list body, so the two
 * stay identical below the head.
 *
 * - `[sectionAction]` - the head's right-aligned action
 * - default - the `<thead>` and `<tbody>` inside the shared `.card > table`
 */
@Component({
  selector: 'blcks-resource-list-section',
  imports: [ResourceListBody],
  templateUrl: './resource-list-section.html',
  styleUrl: './resource-list-section.css',
})
export class ResourceListSection {
  readonly title = input.required<string>();
  readonly subtitle = input('');
  readonly loading = input(false);
  readonly error = input(false);
  readonly empty = input(false);
  readonly errorText = input<string>();
  readonly emptyText = input<string>();
}
