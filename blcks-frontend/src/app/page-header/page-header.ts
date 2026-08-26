import { Component, input } from '@angular/core';

/**
 * Standard page header: a title, an optional subtitle and the page's button bar in
 * the upper right - every button that invokes an action on the page's entity is
 * projected into it via `<ng-content>`. The bar itself is part of this shell, so a
 * call site projects the buttons alone, without a wrapper.
 */
@Component({
  selector: 'blcks-page-header',
  templateUrl: './page-header.html',
})
export class PageHeader {
  readonly title = input.required<string>();
  readonly subtitle = input('');
}
