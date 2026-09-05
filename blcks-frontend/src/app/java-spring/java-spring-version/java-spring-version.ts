import { Component, computed, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';

import {
  JavaSpringControllerService,
  ServicesControllerService,
  ServiceVersionResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { ServiceLoader } from '../../services/editable-service';
import { ServiceView } from '../../services/service-view/service-view';
import { EntityOverviewPanel, serviceTitle } from '../../shared';

/**
 * One stored configuration version of a java-spring service, read-only. The newest version
 * is what the service's own view already shows, so this page only ever renders an older one
 * and a request for the newest redirects there - otherwise one configuration would have two
 * URLs. There is no summary panel and no tab bar: status and health describe the service as
 * it is now, not as this version left it, and the configuration is all there is to show.
 *
 * Back and forward walk the history, ending at the live view on the newest side.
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

  protected readonly serviceName = signal('');

  /** The version this page is of, named the way every other service view names itself. */
  protected readonly title = computed(() =>
    serviceTitle(this.translations, 'java-spring', this.serviceName(), this.version()),
  );
  protected readonly versions = signal<ServiceVersionResponse[]>([]);
  protected readonly versionsLoaded = signal(false);
  /** The history could not be read, which is not the same as the version not being in it. */
  protected readonly loadError = signal(false);

  /** The newest stored version, which the service's own view renders. */
  private readonly newest = computed(() =>
    this.versions().reduce((max, entry) => Math.max(max, entry.version), 0),
  );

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

  protected readonly loadVersion = computed<ServiceLoader>(
    () => (id) => this.javaSpringService.getJavaSpringService(id, this.version()),
  );

  constructor() {
    this.javaSpringService.getJavaSpringService(this.id).subscribe({
      next: (service) => this.serviceName.set(service.name),
      error: () => this.loadError.set(true),
    });
    this.serviceService.getServiceVersions(this.id).subscribe({
      next: (versions) => {
        this.versions.set([...versions].sort((a, b) => a.version - b.version));
        this.versionsLoaded.set(true);
      },
      error: () => {
        this.loadError.set(true);
        this.versionsLoaded.set(true);
      },
    });

    // The newest version is the live view's business. An effect rather than a check when the
    // history lands: browser forward can bring this component to the newest version later,
    // through the parameter stream, and that reader belongs on the live view too.
    effect(() => {
      if (this.versionsLoaded() && !this.loadError() && this.version() >= this.newest()) {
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
