import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  EMPTY,
  Subject,
  catchError,
  debounceTime,
  distinctUntilChanged,
  filter,
  switchMap,
  timer,
} from 'rxjs';

import {
  DeploymentLogLineResponse,
  DeploymentLogPageResponse,
  DeploymentsControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { ServiceEnvironment, serviceEnvironments } from '../../services/service-environments';
import { load, LocalDateTimePipe, Paginator } from '../../shared';

const PAGE_SIZE = 100;
const LIVE_INTERVAL_MS = 3_000;
const SEARCH_DEBOUNCE_MS = 300;

/**
 * Which log is read, and by whose choice. A deployment page names the deployment it is about; a
 * service page names the service and lets the reader pick the environment, because a service can
 * run in more than one at once and those are different machines writing different logs.
 */
export type LogSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

/**
 * The journal of the deployment's machine, newest first. A page reads a window the backend
 * froze on the first request (`windowEnd`, handed back as `until`), so the page numbers stay
 * put while the machine keeps writing; the refresh button and a new search freeze a new one.
 * Live mode instead asks every few seconds for what came after the newest line shown and puts
 * it on top - only on the first page, where "on top" is where new lines belong.
 *
 * The second switch decides what is read at all: this deployment's own records, or those of
 * every deployment of the same service in the same environment. Only a deployment page offers
 * it - a service page is about the service rather than one of its rollouts, so it always reads
 * the wider set and asks nobody.
 *
 * Which deployment is read comes from [source]: a deployment page hands it the deployment, a
 * service page hands it the service. Only the second offers the environment picker, on the
 * toolbar line the search and the switches are on - a deployment runs in exactly one
 * environment, and its page already says which in the header.
 */
@Component({
  selector: 'blcks-deployment-logs',
  imports: [EnvironmentPicker, LocalDateTimePipe, Paginator],
  templateUrl: './deployment-logs.html',
})
export class DeploymentLogs implements OnInit {
  protected readonly t = inject(Translations).messages;

  readonly source = input.required<LogSource>();

  private readonly deploymentsService = inject(DeploymentsControllerService);

  /** The environments a service source runs in; a deployment source leaves it empty. */
  protected readonly environments = signal<ServiceEnvironment[]>([]);
  protected readonly selectedEnvironment = signal<string | null>(null);
  /** Set once a service source answered either way, so the empty state waits for it. */
  private readonly environmentsLoaded = signal(false);

  protected readonly page = signal(0);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly pageData = signal<DeploymentLogPageResponse>({
    lines: [],
    total: 0,
    page: 0,
    pageSize: PAGE_SIZE,
    windowStart: '',
    windowEnd: '',
  });
  protected readonly lines = computed(() => this.pageData().lines);
  protected readonly total = computed(() => this.pageData().total);

  /** A service that was never deployed has no machine and therefore no log. */
  protected readonly notDeployed = computed(
    () => this.environmentsLoaded() && this.environments().length === 0 && !this.loadError(),
  );

  private readonly deploymentId = computed(() => {
    const source = this.source();
    return source.kind === 'deployment'
      ? source.deploymentId
      : (this.environments().find(
          (environment) => environment.environmentId === this.selectedEnvironment(),
        )?.deploymentId ?? null);
  });

  /** What is typed, and what the shown page was asked for; they differ while the debounce runs. */
  protected readonly search = signal('');
  private readonly appliedSearch = signal('');
  private readonly searchTyped = new Subject<string>();

  protected readonly live = signal(false);
  /** Whose page this is; only a deployment's offers the records switch. */
  protected readonly isDeployment = computed(() => this.source().kind === 'deployment');
  /** What the switch is set to. Only read on a deployment page, which is the only one showing it. */
  private readonly deploymentOnlyChoice = signal(true);
  /**
   * On, the default, reads this deployment's own records. Off widens the read to every
   * deployment of the same service in the same environment, so a service's log can be followed
   * across the rollouts it went through instead of restarting at each one.
   *
   * A service page is never on: the reader named a service and an environment, not a rollout,
   * so its log is the whole service's in that environment.
   */
  protected readonly deploymentOnly = computed(
    () => this.isDeployment() && this.deploymentOnlyChoice(),
  );
  /** The window end the backend froze for this page set; null until the first page answered. */
  private until: string | null = null;

  constructor() {
    this.searchTyped
      .pipe(debounceTime(SEARCH_DEBOUNCE_MS), distinctUntilChanged(), takeUntilDestroyed())
      .subscribe((term) => this.applySearch(term));

    // deliberately not the shared poll(): live is a switch the reader flips, and only the first
    // page can take new lines on top
    timer(LIVE_INTERVAL_MS, LIVE_INTERVAL_MS)
      .pipe(
        filter(
          () => this.live() && this.page() === 0 && !this.loading() && this.deploymentId() !== null,
        ),
        switchMap(() =>
          this.deploymentsService
            .getDeploymentLogs(
              this.deploymentId()!,
              undefined,
              PAGE_SIZE,
              this.appliedSearch() || undefined,
              undefined,
              this.newestTime(),
              this.deploymentOnly(),
            )
            .pipe(
              catchError(() => {
                this.loadError.set(true);
                return EMPTY;
              }),
            ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((update) => {
        this.loadError.set(false);
        if (update.lines.length === 0) {
          return;
        }
        this.pageData.update((current) => ({
          ...current,
          lines: [...update.lines, ...current.lines].slice(0, PAGE_SIZE),
          total: current.total + update.lines.length,
        }));
      });
  }

  /** Not the constructor: an input is only set once the component is initialised. */
  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'deployment') {
      this.load();
      return;
    }
    serviceEnvironments(this.deploymentsService, source.serviceId).subscribe({
      next: (environments) => {
        this.environments.set(environments);
        this.selectedEnvironment.set(environments[0]?.environmentId ?? null);
        this.environmentsLoaded.set(true);
        this.load();
      },
      error: () => {
        this.environmentsLoaded.set(true);
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  /**
   * Another environment is another machine's journal: the same reader with the same question, so
   * the search and the switches stay, while the frozen window and the page numbers start over.
   */
  protected onEnvironmentChange(environmentId: string): void {
    this.selectedEnvironment.set(environmentId);
    this.refresh();
  }

  protected onSearchInput(term: string): void {
    this.search.set(term);
    this.searchTyped.next(term);
  }

  /** Enter applies what is typed right away instead of waiting out the debounce. */
  protected onSearchSubmit(): void {
    this.applySearch(this.search());
  }

  protected onPageChange(page: number): void {
    this.page.set(page);
    if (page > 0) {
      this.live.set(false);
    }
    this.load();
  }

  protected toggleLive(on: boolean): void {
    this.live.set(on);
  }

  /** A different set of records, so the page numbers and the frozen window start over. */
  protected toggleDeploymentOnly(on: boolean): void {
    this.deploymentOnlyChoice.set(on);
    this.refresh();
  }

  /** A new window: the first page again, ending now. */
  protected refresh(): void {
    this.until = null;
    this.page.set(0);
    this.load();
  }

  private applySearch(term: string): void {
    if (term === this.appliedSearch()) {
      return;
    }
    this.appliedSearch.set(term);
    this.refresh();
  }

  private load(): void {
    const id = this.deploymentId();
    if (id === null) {
      return;
    }
    load(
      this.deploymentsService.getDeploymentLogs(
        id,
        this.page(),
        PAGE_SIZE,
        this.appliedSearch() || undefined,
        this.until ?? undefined,
        undefined,
        this.deploymentOnly(),
      ),
      { loading: this.loading, error: this.loadError, value: this.pageData },
      (page) => {
        this.until ??= page.windowEnd;
      },
    );
  }

  private newestTime(): string {
    return this.lines()[0]?.time ?? this.pageData().windowEnd;
  }

  /**
   * The theme's log level scale, one class per level - the level names are the class
   * suffixes, so there is nothing to keep in step here when a level is added. A record no
   * level could be found for gets none, and renders as a plain dash.
   */
  protected levelClass(level: DeploymentLogLineResponse.LevelEnum | undefined): string {
    return level ? `log-level-${level}` : '';
  }
}
