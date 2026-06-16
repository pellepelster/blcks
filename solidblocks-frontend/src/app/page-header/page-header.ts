import { Component, input } from '@angular/core';

/**
 * Standard page header: a title, an optional subtitle and a right-aligned action
 * slot (projected via `<ng-content>`), e.g. a primary button or a cancel link.
 */
@Component({
  selector: 'app-page-header',
  imports: [],
  templateUrl: './page-header.html',
})
export class PageHeader {
  readonly title = input.required<string>();
  readonly subtitle = input('');
}
