import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

/**
 * The tenant's environments. How many one tenant may hold is the backend's alone
 * (`solidblocks.limits.environments-per-tenant`, a setting of the installation), so the action is
 * always offered and a full tenant learns the limit from the refused create - a number mirrored
 * here would drift from the enforced one, and it differs between installations.
 */
@Component({
  selector: 'blcks-environment-list',
  imports: [ResourceListPage, RouterLink, StatusCell, HealthCell],
  templateUrl: './environment-list.html',
})
export class EnvironmentList {
  protected readonly t = inject(Translations).messages;

  protected readonly environments = loaded<EnvironmentResponse[]>(
    inject(EnvironmentsControllerService).listEnvironments(),
    [],
  );
}
