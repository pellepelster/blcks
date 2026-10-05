import { Component, input } from '@angular/core';

import { PageHeader } from '../../page-header/page-header';
import { ResourceListBody } from './resource-list-body';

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
  readonly fullWidth = input(false);
}
