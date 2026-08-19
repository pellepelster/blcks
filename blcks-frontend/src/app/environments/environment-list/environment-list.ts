import { Component, inject } from '@angular/core';

import { EnvironmentResponse, EnvironmentsControllerService } from '../../api';
import { Translations } from '../../i18n';
import { loaded, ResourceListPage } from '../../shared';

@Component({
  selector: 'blcks-environment-list',
  imports: [ResourceListPage],
  templateUrl: './environment-list.html',
})
export class EnvironmentList {
  protected readonly t = inject(Translations).messages;

  protected readonly environments = loaded<EnvironmentResponse[]>(
    inject(EnvironmentsControllerService).listEnvironments(),
    [],
  );
}
