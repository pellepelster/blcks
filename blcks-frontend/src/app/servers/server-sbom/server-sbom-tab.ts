import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';

import { ServersControllerService } from '../../api';
import { Translations } from '../../i18n';
import { LocalDateTimePipe, Paginator, pagedList } from '../../shared';
import { ResourceListBody } from '../../shared/resource-list/resource-list-body';

/** What the endpoint answers at most, so asking for more would only be refused down to this. */
const PAGE_SIZE = 25;

/** Long enough that typing a package name is one request, short enough to feel immediate. */
const SEARCH_DEBOUNCE_MS = 300;

/**
 * The "SBOM" tab of a server's view: the packages the server has installed, as its newest scan
 * reports them, searchable and paged.
 *
 * The backend reads the newest scan alone, because an older one says what the server had installed
 * in the past and the reader is asking what it has now.
 *
 * The search goes to the backend rather than the page on screen: a server holds thousands of
 * packages and only a page is here, so filtering locally would search the 25 visible rows.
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

  /**
   * The packages of the page shown. The search is read inside the request, so applying a new one
   * and resetting to the first page is one call.
   */
  protected readonly packages = pagedList(
    (page, pageSize) =>
      this.serversService.listServerSbom(
        this.serverId,
        this.appliedSearch() || undefined,
        page,
        pageSize,
      ),
    { pageSize: PAGE_SIZE },
  );

  /** Set once a search is in force, which is what tells the empty state which of the two it is. */
  protected readonly searching = computed(() => this.appliedSearch().length > 0);

  /**
   * When the scan behind this page was made. Read off the rows rather than from the page, because
   * only a row knows - a page with no rows was answered by no scan.
   */
  protected readonly scannedAt = computed(() => this.packages.items()[0]?.reportCreated ?? null);

  constructor() {
    this.searchTyped
      .pipe(debounceTime(SEARCH_DEBOUNCE_MS), distinctUntilChanged(), takeUntilDestroyed())
      .subscribe((term) => this.applySearch(term));
  }

  protected onSearchInput(term: string): void {
    this.search.set(term);
    this.searchTyped.next(term);
  }

  /** Enter applies what is typed right away instead of waiting out the debounce. */
  protected onSearchSubmit(): void {
    this.applySearch(this.search());
  }

  protected refresh(): void {
    this.packages.refresh();
  }

  /** A different search is a different list, so it starts at its first page. */
  private applySearch(term: string): void {
    if (term === this.appliedSearch()) {
      return;
    }
    this.appliedSearch.set(term);
    // A different search is a different list: back to its first page, read at once.
    this.packages.reset();
  }
}
