import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';

import { ServerSbomPackagePageResponse, ServersControllerService } from '../../api';
import { Translations } from '../../i18n';
import { LocalDateTimePipe, Paginator, loadOn } from '../../shared';
import { ResourceListBody } from '../../shared/resource-list/resource-list-body';

/** What the endpoint answers at most, so asking for more would only be refused down to this. */
const PAGE_SIZE = 25;

/** Long enough that typing a package name is one request, short enough to feel immediate. */
const SEARCH_DEBOUNCE_MS = 300;

/**
 * The "SBOM" tab of a server's view: the packages the machine has installed, as its newest scan
 * reports them, searchable and paged.
 *
 * Only the newest scan is read, which the backend decides - an older one says what the machine had
 * installed at some point in the past, and a reader here is asking what it has now.
 *
 * The search is sent to the backend rather than applied to the page on screen: a machine holds
 * thousands of packages and only a page of them is ever here, so filtering locally would search
 * the 25 rows the reader can already see.
 */
@Component({
  selector: 'blcks-server-sbom-tab',
  imports: [ResourceListBody, Paginator, LocalDateTimePipe],
  templateUrl: './server-sbom-tab.html',
})
export class ServerSbomTab {
  private readonly serversService = inject(ServersControllerService);
  protected readonly t = inject(Translations).messages;

  private readonly serverId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  /** What is typed, and what the shown page was asked for; they differ while the debounce runs. */
  protected readonly search = signal('');
  private readonly appliedSearch = signal('');
  private readonly searchTyped = new Subject<string>();

  protected readonly page = signal(0);

  /** Bumped by the refresh button, so asking for the same page again is still a new request. */
  private readonly nonce = signal(0);

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly pageData = signal<ServerSbomPackagePageResponse>({
    entries: [],
    total: 0,
    page: 0,
    pageSize: PAGE_SIZE,
  });

  protected readonly entries = computed(() => this.pageData().entries);
  protected readonly total = computed(() => this.pageData().total);

  /** Set once a search is in force, which is what tells the empty state which of the two it is. */
  protected readonly searching = computed(() => this.appliedSearch().length > 0);

  /**
   * When the scan behind this page was made. Read off the rows rather than from the page, because
   * only a row knows - a page with no rows was answered by no scan.
   */
  protected readonly scannedAt = computed(() => this.entries()[0]?.reportCreated ?? null);

  /** What a read is: change any part of it and another read is due. */
  private readonly request = computed(() => ({
    page: this.page(),
    search: this.appliedSearch(),
    nonce: this.nonce(),
  }));

  constructor() {
    this.searchTyped
      .pipe(debounceTime(SEARCH_DEBOUNCE_MS), distinctUntilChanged(), takeUntilDestroyed())
      .subscribe((term) => this.applySearch(term));

    // loadOn drops the read before it, so a reader who keeps typing sees what they last asked
    // for, whatever order the answers arrive in.
    loadOn(
      this.request,
      ({ page, search }) =>
        this.serversService.listServerSbom(this.serverId, search || undefined, page, PAGE_SIZE),
      { loading: this.loading, error: this.loadError, value: this.pageData },
    );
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
  }

  protected refresh(): void {
    this.nonce.update((value) => value + 1);
  }

  /** A different search is a different list, so it starts at its first page. */
  private applySearch(term: string): void {
    if (term === this.appliedSearch()) {
      return;
    }
    this.appliedSearch.set(term);
    this.page.set(0);
  }
}
