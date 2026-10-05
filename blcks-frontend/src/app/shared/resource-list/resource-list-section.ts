import { Component, input } from '@angular/core';

import { ResourceListBody } from './resource-list-body';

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
