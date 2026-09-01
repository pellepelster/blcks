import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { JavaSpringControllerService, JavaSpringResponse } from '../../api';
import { Translations } from '../../i18n';
import { ResourceListPage, ServiceEnvironmentsCell, loaded, serviceListTitle } from '../../shared';

@Component({
  selector: 'blcks-java-spring-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell],
  templateUrl: './java-spring-list.html',
})
export class JavaSpringList {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** "javaSpring services", named the way a reader knows the type. */
  protected readonly title = computed(() => serviceListTitle(this.translations, 'java-spring'));

  protected readonly services = loaded<JavaSpringResponse[]>(
    inject(JavaSpringControllerService).listJavaSpringServices(),
    [],
  );
}
