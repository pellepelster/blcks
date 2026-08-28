import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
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
import { load, LocalDateTimePipe, Paginator } from '../../shared';

const PAGE_SIZE = 100;
const LIVE_INTERVAL_MS = 3_000;
const SEARCH_DEBOUNCE_MS = 300;

/**
 * The journal of the deployment's machine, newest first. A page reads a window the backend
 * froze on the first request (`windowEnd`, handed back as `until`), so the page numbers stay
 * put while the machine keeps writing; the refresh button and a new search freeze a new one.
 * Live mode instead asks every few seconds for what came after the newest line shown and puts
 * it on top - only on the first page, where "on top" is where new lines belong.
 *
 * The second switch decides what is read at all: this deployment's own records, or those of
 * every deployment of the same service in the same environment.
 *
 * Which deployment is read comes from the route on the deployment's own page, or from
 * [deploymentId] where a service page shows the log of what it currently runs.
 */
@Component({
  selector: 'blcks-deployment-logs',
  imports: [LocalDateTimePipe, Paginator],
  templateUrl: './deployment-logs.html',
})
export class DeploymentLogs implements OnInit {
  protected readonly t = inject(Translations).messages;

  /**
   * The deployment to read, for a page that is not the deployment's own. Unset, the route's
   * `:id` is the deployment - which is what the deployment page's own tab relies on.
   */
  readonly deploymentId = input<string | null>(null);

  private readonly deploymentsService = inject(DeploymentsControllerService);
  private readonly routeId = inject(ActivatedRoute).snapshot.paramMap.get('id');

  private id(): string {
    return this.deploymentId() ?? this.routeId!;
  }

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

  /** What is typed, and what the shown page was asked for; they differ while the debounce runs. */
  protected readonly search = signal('');
  private readonly appliedSearch = signal('');
  private readonly searchTyped = new Subject<string>();

  protected readonly live = signal(false);
  /**
   * On, the default, reads this deployment's own records. Off widens the read to every
   * deployment of the same service in the same environment, so a service's log can be followed
   * across the rollouts it went through instead of restarting at each one.
   */
  protected readonly deploymentOnly = signal(true);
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
        filter(() => this.live() && this.page() === 0 && !this.loading()),
        switchMap(() =>
          this.deploymentsService
            .getDeploymentLogs(
              this.id(),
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
    this.load();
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
    this.deploymentOnly.set(on);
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
    load(
      this.deploymentsService.getDeploymentLogs(
        this.id(),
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
