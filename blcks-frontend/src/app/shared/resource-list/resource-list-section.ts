import { Component, input } from '@angular/core';

import { ResourceListBody } from './resource-list-body';

/**
 * Shell for a resource list embedded in another view (e.g. the home page's services
 * and domains overviews): a terminal-style hairline section head - title, subtitle and
 * the action - above the shared {@link ResourceListBody} skeleton.
 *
 * The page counterpart is {@link ResourceListPage}; both render the same list body, so
 * an embedded list and a full page list stay visually identical below the head.
 *
 * - `[sectionAction]` - the head's right-aligned action (e.g. a "+ Add" button)
 * - default - the `<thead>`/`<tbody>` rendered inside the shared `.card > table`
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
