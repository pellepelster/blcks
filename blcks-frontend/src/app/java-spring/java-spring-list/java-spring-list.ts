import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { JavaSpringControllerService, JavaSpringResponse } from '../../api';
import { Translations } from '../../i18n';
import { ResourceListPage, ServiceEnvironmentsCell, loaded } from '../../shared';

@Component({
  selector: 'blcks-java-spring-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell],
  templateUrl: './java-spring-list.html',
})
export class JavaSpringList {
  protected readonly t = inject(Translations).messages;

  protected readonly services = loaded<JavaSpringResponse[]>(
    inject(JavaSpringControllerService).listJavaSpringServices(),
    [],
  );
}
