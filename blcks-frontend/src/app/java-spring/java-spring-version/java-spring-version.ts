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

/**
 * One stored configuration version of a java-spring service, read-only. The service's own view
 * shows the newest version, so this page renders an older one and a request for the newest
 * redirects there. There is no summary panel and no tab bar, because status and health describe
 * the service now rather than as this version left it.
 *
 * Back and forward walk the history, ending at the live view on the newest side.
 *
 * The service is read once at the version the route names: its name titles the page, and the
 * read-only view renders from that answer.
 */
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

  /**
   * Read from the parameter stream, not from the snapshot: back and forward navigate
   * between two versions of the same route, which Angular serves by reusing this component.
   */
  protected readonly version = toSignal(
    this.route.paramMap.pipe(map((params) => Number(params.get('version')))),
    { initialValue: Number(this.route.snapshot.paramMap.get('version')) },
  );

  /** The service as this version left it; read again for every version the route reaches. */
  private readonly versioned = signal<JavaSpringResponse | null>(null);
  private readonly versionedLoading = signal(true);
  private readonly versionedError = signal(false);

  protected readonly serviceName = computed(() => this.versioned()?.name ?? '');

  /** Titled like every service view, by the kind and the name; the panel names the version. */
  protected readonly title = computed(() =>
    serviceTitle(this.translations, 'java-spring', this.serviceName()),
  );
  protected readonly versions = signal<ServiceVersionResponse[]>([]);
  protected readonly versionsLoaded = signal(false);
  /** The history could not be read, which is not the same as the version not being in it. */
  protected readonly loadError = computed(() => this.historyError() || this.versionedError());
  private readonly historyError = signal(false);

  /** The newest stored version, which the service's own view renders. */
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

  /** The next older version, or null at the oldest one. */
  protected readonly older = computed(() => this.neighbour(-1));

  /**
   * The next newer version, or null when that is the newest - the live view shows it, and
   * [newerLink] routes there instead.
   */
  protected readonly newer = computed(() => {
    const next = this.neighbour(1);
    return next === null || next === this.newest() ? null : next;
  });

  /** Where forward goes: the next version, or the service itself once that is the newest. */
  protected readonly newerLink = computed(() => {
    const next = this.newer();
    if (next !== null) {
      return ['/services/java-spring', this.id, 'versions', next];
    }
    return this.neighbour(1) === null ? null : ['/services/java-spring', this.id];
  });

  /**
   * What the read-only view renders: the answer already in, handed over as a loader. Null until
   * it is, so the view is not given nothing to show; a new function per answer, which is what
   * makes the view read again when the route moves to another version.
   */
  protected readonly loadVersion = computed<ServiceLoader | null>(() => {
    const service = this.versioned();
    return service ? () => of(service) : null;
  });

  constructor() {
    // the version tells two open tabs of one service apart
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
    // The newest versions, which is what the previous/next navigation walks. The console has no
    // version list to page, so it reads the largest page the backend serves rather than a window.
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

    // The newest version is the live view's business. An effect rather than a check when the
    // history lands: browser forward can bring this component to the newest version later,
    // through the parameter stream, and that reader belongs on the live view too.
    effect(() => {
      if (this.versionsLoaded() && !this.historyError() && this.version() >= this.newest()) {
        this.router.navigate(['/services/java-spring', this.id]);
      }
    });
  }

  /** The stored version [offset] steps away, so a pruned version is stepped over. */
  private neighbour(offset: number): number | null {
    const stored = this.versions().map((entry) => entry.version);
    const index = stored.indexOf(this.version());
    if (index < 0) {
      return null;
    }
    return stored[index + offset] ?? null;
  }
}
