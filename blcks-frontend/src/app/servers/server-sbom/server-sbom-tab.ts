import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { Subject, debounceTime, distinctUntilChanged } from 'rxjs';

import { ServersControllerService } from '../../api';
import { Translations } from '../../i18n';
import { LocalDateTimePipe, Paginator, pagedList } from '../../shared';
import { ResourceListBody } from '../../shared/resource-list/resource-list-body';

const PAGE_SIZE = 25;

const SEARCH_DEBOUNCE_MS = 300;

@Component({
  selector: 'blcks-server-sbom-tab',
  imports: [ResourceListBody, Paginator, LocalDateTimePipe],
  templateUrl: './server-sbom-tab.html',
})
export class ServerSbomTab {
  private readonly serversService = inject(ServersControllerService);
  protected readonly t = inject(Translations).messages;

  private readonly serverId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly search = signal('');
  private readonly appliedSearch = signal('');
  private readonly searchTyped = new Subject<string>();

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

  protected readonly searching = computed(() => this.appliedSearch().length > 0);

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

  protected onSearchSubmit(): void {
    this.applySearch(this.search());
  }

  protected refresh(): void {
    this.packages.refresh();
  }

  private applySearch(term: string): void {
    if (term === this.appliedSearch()) {
      return;
    }
    this.appliedSearch.set(term);
    this.packages.reset();
  }
}
