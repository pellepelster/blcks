import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  EMPTY,
  Observable,
  Subject,
  catchError,
  debounceTime,
  distinctUntilChanged,
  filter,
  map,
  merge,
  of,
  switchMap,
  timer,
} from 'rxjs';

import {
  DeploymentLogLineResponse,
  DeploymentLogPageResponse,
  DeploymentsControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../../services/service-environments';
import { LocalDateTimePipe, Paginator } from '../../shared';

type LogResult =
  | { readonly kind: 'page' | 'live'; readonly ok: true; readonly value: DeploymentLogPageResponse }
  | { readonly kind: 'page' | 'live'; readonly ok: false };

const PAGE_SIZE = 100;
const LIVE_INTERVAL_MS = 3_000;
const SEARCH_DEBOUNCE_MS = 300;

export type LogSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

@Component({
  selector: 'blcks-deployment-logs',
  imports: [EnvironmentScope, LocalDateTimePipe, Paginator],
  templateUrl: './deployment-logs.html',
})
export class DeploymentLogs implements OnInit {
  protected readonly t = inject(Translations).messages;

  readonly source = input.required<LogSource>();

  private readonly deploymentsService = inject(DeploymentsControllerService);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly page = signal(0);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly pageData = signal<DeploymentLogPageResponse>({
    items: [],
    total: 0,
    page: 0,
    pageSize: PAGE_SIZE,
    windowStart: '',
    windowEnd: '',
  });
  protected readonly lines = computed(() => this.pageData().items);
  protected readonly total = computed(() => this.pageData().total);

  private readonly deploymentId = computed(() => {
    const source = this.source();
    return source.kind === 'deployment' ? source.deploymentId : this.choice.selectedDeployment();
  });

  protected readonly search = signal('');
  private readonly appliedSearch = signal('');
  private readonly searchTyped = new Subject<string>();

  protected readonly live = signal(false);
  protected readonly isDeployment = computed(() => this.source().kind === 'deployment');
  private readonly deploymentOnlyChoice = signal(true);
  protected readonly deploymentOnly = computed(
    () => this.isDeployment() && this.deploymentOnlyChoice(),
  );
  private until: string | null = null;

  private readonly reload = new Subject<void>();

  constructor() {
    this.searchTyped
      .pipe(debounceTime(SEARCH_DEBOUNCE_MS), distinctUntilChanged(), takeUntilDestroyed())
      .subscribe((term) => this.applySearch(term));

    const live = timer(LIVE_INTERVAL_MS, LIVE_INTERVAL_MS).pipe(
      filter(
        () => this.live() && this.page() === 0 && !this.loading() && this.deploymentId() !== null,
      ),
      map(() => 'live' as const),
    );

    merge(this.reload.pipe(map(() => 'page' as const)), live)
      .pipe(
        switchMap((kind) => (kind === 'page' ? this.readPage() : this.readNewer())),
        takeUntilDestroyed(),
      )
      .subscribe((result) => {
        if (!result.ok) {
          this.loadError.set(true);
          this.loading.set(false);
          return;
        }

        this.loadError.set(false);
        if (result.kind === 'page') {
          this.pageData.set(result.value);
          this.until ??= result.value.windowEnd;
          this.loading.set(false);
          return;
        }

        if (result.value.items.length === 0) {
          return;
        }
        this.pageData.update((current) => ({
          ...current,
          items: [...result.value.items, ...current.items].slice(0, PAGE_SIZE),
          total: current.total + result.value.items.length,
        }));
      });
  }

  private readPage(): Observable<LogResult> {
    const id = this.deploymentId();
    if (id === null) {
      return EMPTY;
    }
    this.loading.set(true);
    return this.answered(
      'page',
      this.deploymentsService.listDeploymentLogs(
        id,
        this.page(),
        PAGE_SIZE,
        this.appliedSearch() || undefined,
        this.until ?? undefined,
        undefined,
        this.deploymentOnly(),
      ),
    );
  }

  private readNewer(): Observable<LogResult> {
    const id = this.deploymentId();
    if (id === null) {
      return EMPTY;
    }
    return this.answered(
      'live',
      this.deploymentsService.listDeploymentLogs(
        id,
        undefined,
        PAGE_SIZE,
        this.appliedSearch() || undefined,
        undefined,
        this.newestTime(),
        this.deploymentOnly(),
      ),
    );
  }

  private answered(
    kind: 'page' | 'live',
    request: Observable<DeploymentLogPageResponse>,
  ): Observable<LogResult> {
    return request.pipe(
      map((value) => ({ kind, ok: true as const, value })),
      catchError(() => of({ kind, ok: false as const })),
    );
  }

  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'deployment') {
      this.load();
      return;
    }
    this.choice.read(this.deploymentsService, source.serviceId).subscribe({
      next: () => this.load(),
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  protected onEnvironmentChange(environmentId: string): void {
    this.choice.picked.set(environmentId);
    this.refresh();
  }

  protected onSearchInput(term: string): void {
    this.search.set(term);
    this.searchTyped.next(term);
  }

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

  protected toggleDeploymentOnly(on: boolean): void {
    this.deploymentOnlyChoice.set(on);
    this.refresh();
  }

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
    this.reload.next();
  }

  private newestTime(): string {
    return this.lines()[0]?.time ?? this.pageData().windowEnd;
  }

  protected levelClass(level: DeploymentLogLineResponse.LevelEnum | undefined): string {
    return level ? `log-level-${level}` : '';
  }
}
