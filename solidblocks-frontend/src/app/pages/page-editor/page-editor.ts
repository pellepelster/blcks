import { Component } from '@angular/core';

import { ServiceEditor } from '../../services/service-editor/service-editor';

/**
 * Editor for services of type `pages`: hosts the generic {@link ServiceEditor}
 * scoped to the type. Pages-specific components go through its
 * `[before-form]` / `[after-form]` slots when needed.
 */
@Component({
  selector: 'app-page-editor',
  imports: [ServiceEditor],
  templateUrl: './page-editor.html',
})
export class PageEditor {}
