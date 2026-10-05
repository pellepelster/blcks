import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { HealthCell, loaded, ResourceListPage, StatusCell } from '../../shared';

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
