import { Component, signal } from '@angular/core';

import { ServiceResponse } from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { PageDeploymentHint } from './page-deployment-hint';

/**
 * Editor for services of type `pages`: hosts the generic {@link ServiceEditor}
 * scoped to the type and adds the pages-specific components through its
 * `[before-form]` / `[after-form]` slots.
 */
@Component({
  selector: 'app-page-editor',
  imports: [ServiceEditor, PageDeploymentHint],
  templateUrl: './page-editor.html',
})
export class PageEditor {
  protected readonly page = signal<ServiceResponse | null>(null);
}
