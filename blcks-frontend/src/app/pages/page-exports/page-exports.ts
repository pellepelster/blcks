import { Component, inject } from '@angular/core';

import { Translations } from '../../i18n';
import { ServiceExports } from '../../services/service-exports/service-exports';

/**
 * "Exports" tab of the pages view: the shared {@link ServiceExports}, which requests a takeout of
 * the service and downloads the archive. Nothing about that is specific to a page - what a page
 * has published is exported through the same endpoints as any other type's data, so all this adds
 * is the sentence saying what is in the archive.
 */
@Component({
  selector: 'blcks-page-exports',
  imports: [ServiceExports],
  template: `<blcks-service-exports [description]="t().pages.exports.description" />`,
})
export class PageExports {
  protected readonly t = inject(Translations).messages;
}
