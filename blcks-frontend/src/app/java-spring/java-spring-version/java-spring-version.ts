import { Component, computed, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map, of } from 'rxjs';

import {
  JavaSpringControllerService,
  JavaSpringResponse,
  ServicesControllerService,
  ServiceVersionResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceLoader } from '../../services/editable-service';
import { ServiceView } from '../../services/service-view/service-view';
import { newestVersion, sortedVersions } from '../../services/service-versions';
import {
  EntityOverviewPanel,
  loadOn,
  serviceTitle,
  usePageTitle,
  WHOLE_LIST_PAGE_SIZE,
} from '../../shared';

@Component({
  selector: 'blcks-java-spring-version',
  imports: [RouterLink, PageHeader, ServiceView, EntityOverviewPanel],
  templateUrl: './java-spring-version.html',
})
export class JavaSpringVersion {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly javaSpringService = inject(JavaSpringControllerService);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  protected readonly id = this.route.snapshot.paramMap.get('id')!;

  protected readonly version = toSignal(
    this.route.paramMap.pipe(map((params) => Number(params.get('version')))),
    { initialValue: Number(this.route.snapshot.paramMap.get('version')) },
  );

  private readonly versioned = signal<JavaSpringResponse | null>(null);
  private readonly versionedLoading = signal(true);
  private readonly versionedError = signal(false);

  protected readonly serviceName = computed(() => this.versioned()?.name ?? '');

  protected readonly title = computed(() =>
    serviceTitle(this.translations, 'java-spring', this.serviceName()),
  );
  protected readonly versions = signal<ServiceVersionResponse[]>([]);
  protected readonly versionsLoaded = signal(false);
  protected readonly loadError = computed(() => this.historyError() || this.versionedError());
  private readonly historyError = signal(false);

  private readonly newest = computed(() => newestVersion(this.versions()) ?? 0);

  protected readonly notFound = computed(
    () =>
      this.versionsLoaded() &&
      !this.loadError() &&
      !this.versions().some((entry) => entry.version === this.version()),
  );

  protected readonly timestamp = computed(
    () => this.versions().find((entry) => entry.version === this.version())?.timestamp,
  );

  protected readonly older = computed(() => this.neighbour(-1));

  protected readonly newer = computed(() => {
    const next = this.neighbour(1);
    return next === null || next === this.newest() ? null : next;
  });

  protected readonly newerLink = computed(() => {
    const next = this.newer();
    if (next !== null) {
      return ['/services/java-spring', this.id, 'versions', next];
    }
    return this.neighbour(1) === null ? null : ['/services/java-spring', this.id];
  });

  protected readonly loadVersion = computed<ServiceLoader | null>(() => {
    const service = this.versioned();
    return service ? () => of(service) : null;
  });

  constructor() {
    usePageTitle(() =>
      this.title()
        ? this.translations.format(this.t().javaSpring.version.pageTitle, {
            title: this.title(),
            version: this.version(),
          })
        : '',
    );
    loadOn(
      this.version,
      (version) => this.javaSpringService.getJavaSpringService(this.id, version),
      {
        loading: this.versionedLoading,
        error: this.versionedError,
        value: this.versioned,
      },
    );
    this.serviceService.listServiceVersions(this.id, 0, WHOLE_LIST_PAGE_SIZE).subscribe({
      next: ({ items: versions }) => {
        this.versions.set(sortedVersions(versions));
        this.versionsLoaded.set(true);
      },
      error: () => {
        this.historyError.set(true);
        this.versionsLoaded.set(true);
      },
    });

    effect(() => {
      if (this.versionsLoaded() && !this.historyError() && this.version() >= this.newest()) {
        this.router.navigate(['/services/java-spring', this.id]);
      }
    });
  }

  private neighbour(offset: number): number | null {
    const stored = this.versions().map((entry) => entry.version);
    const index = stored.indexOf(this.version());
    if (index < 0) {
      return null;
    }
    return stored[index + offset] ?? null;
  }
}
