import { Component, input } from '@angular/core';

/**
 * Standard page header: a title, an optional subtitle and the page's action bar in the
 * upper right, projected via `<ng-content>`. An entity view projects one `btn-group` that
 * holds every action on its entity; a view without actions projects nothing. See
 * FRONTEND.md, "A view's actions sit in one button bar".
 */
@Component({
  selector: 'blcks-page-header',
  templateUrl: './page-header.html',
})
export class PageHeader {
  readonly title = input.required<string>();
  readonly subtitle = input('');
}
