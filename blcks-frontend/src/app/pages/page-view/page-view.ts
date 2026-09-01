import { Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceDeploy } from '../../services/service-deploy/service-deploy';
import { EntityOverviewPanel } from '../../shared';
import { PageStore } from '../page-store';

/**
 * Read-only shell for a service of type `pages`: title, the shared {@link EntityOverviewPanel}
 * summary card, then a secondary navigation whose tabs are child routes (see pages.routes.ts).
 *
 * The page itself is read once by {@link PageStore}, which the `:id` route provides, so the
 * tabs below render from what this shell already loaded.
 */
@Component({
  selector: 'blcks-page-view',
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    PageHeader,
    EntityOverviewPanel,
    ServiceDeploy,
  ],
  templateUrl: './page-view.html',
  // the tabs are rendered in this component's outlet, so they inherit this injector and
  // read the page from the store instead of asking for it again
  providers: [PageStore],
})
export class PageView {
  protected readonly t = inject(Translations).messages;

  protected readonly store = inject(PageStore);

  protected readonly service = computed(() => this.store.view.value().page);
  protected readonly status = computed(() => this.store.view.value().status);

  /**
   * The newest stored version, which is what the service currently is and what deploying it
   * rolls out. The pages response carries no version, so it is read off the history. Null
   * until that answer is in - version 0 is a real version and a falsy number, so callers
   * test against null.
   */
  protected readonly currentVersion = computed(() => {
    const stored = [...this.store.view.value().versions].sort((a, b) => a.version - b.version);
    return stored.length > 0 ? stored[stored.length - 1].version : null;
  });
}
