import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { EntityOverviewPanel, loaded, RequestState } from '../../shared';

/**
 * A read-only view of one environment, like the domain view: the title and the shared
 * {@link EntityOverviewPanel} summary card.
 *
 * No tabs and no store, because an environment holds nothing below itself that is read separately;
 * its servers and deployments are listed under their own sections. A tab added later brings a store
 * with it, as the domain view has one.
 *
 * The panel shows no updated date, because an environment carries none: what changes is recorded
 * against the resources in it.
 */
@Component({
  selector: 'blcks-environment-view',
  imports: [PageHeader, EntityOverviewPanel, RequestState],
  templateUrl: './environment-view.html',
})
export class EnvironmentView {
  private readonly environmentsService = inject(EnvironmentsControllerService);

  protected readonly t = inject(Translations).messages;

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly environment = loaded<EnvironmentResponse | null>(
    this.environmentsService.getEnvironment(this.id),
    null,
  );
}
