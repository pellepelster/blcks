import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { JavaSpringControllerService } from '../../api';
import { Translations } from '../../i18n';
import {
  pagedList,
  Paginator,
  ResourceListPage,
  ServiceEnvironmentsCell,
  serviceListTitle,
  STATUS_POLL_MS,
} from '../../shared';

/** How many services one page holds. */
const PAGE_SIZE = 25;

@Component({
  selector: 'blcks-java-spring-list',
  imports: [RouterLink, ResourceListPage, ServiceEnvironmentsCell, Paginator],
  templateUrl: './java-spring-list.html',
})
export class JavaSpringList {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** "javaSpring services", named the way a reader knows the type. */
  protected readonly title = computed(() => serviceListTitle(this.translations, 'java-spring'));

  private readonly javaSpringControllerService = inject(JavaSpringControllerService);

  protected readonly services = pagedList(
    (page, pageSize) => this.javaSpringControllerService.listJavaSpringServices(page, pageSize),
    { pageSize: PAGE_SIZE, pollMs: STATUS_POLL_MS },
  );
}
