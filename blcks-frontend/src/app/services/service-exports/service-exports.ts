import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { catchError, EMPTY, filter, switchMap, timer } from 'rxjs';

import { ErrorMessageResponse, TakeoutResponse, TakeoutsControllerService } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import {
  formatBytes,
  load,
  LocalDateTimePipe,
  saveBlob,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

/** Statuses an export still moves out of on its own. */
const PENDING = ['created', 'running'];

const POLL_INTERVAL_MS = 5000;

/**
 * The "Exports" tab a service type's view hosts: request a takeout of what the service holds, and
 * download the archive once it is ready. Producing one is asynchronous, so the table refreshes
 * itself while an export is on its way.
 *
 * Nothing here is specific to a type - a takeout is requested, polled and downloaded through the
 * same endpoints whatever produced it, and only [description] says what a tenant is exporting.
 */
@Component({
  selector: 'blcks-service-exports',
  imports: [FormErrors, LocalDateTimePipe, StatusColorPipe, StatusLabelPipe],
  templateUrl: './service-exports.html',
})
export class ServiceExports {
  /** What this type's archive holds, in one sentence: the only copy on the tab that differs. */
  readonly description = input.required<string>();

  protected readonly t = inject(Translations).messages;

  private readonly takeoutsService = inject(TakeoutsControllerService);
  private readonly service = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly takeouts = signal<TakeoutResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly submitting = signal(false);
  /** Id of the export currently being fetched, so only its own button waits. */
  protected readonly downloading = signal<string | null>(null);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly pending = computed(() =>
    this.takeouts().some((takeout) => PENDING.includes(takeout.status)),
  );

  constructor() {
    load(this.list(), {
      loading: this.loading,
      error: this.loadError,
      value: this.takeouts,
    });

    // deliberately not the shared poll(): it would keep asking forever, and an export
    // reaches a terminal status within minutes while this tab may stay open for hours.
    // A failed tick is reported and swallowed - an error would end the polling for good.
    timer(POLL_INTERVAL_MS, POLL_INTERVAL_MS)
      .pipe(
        filter(() => this.pending()),
        switchMap(() =>
          this.list().pipe(
            catchError(() => {
              this.loadError.set(true);
              return EMPTY;
            }),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe({
        next: (takeouts) => {
          this.takeouts.set(takeouts);
          this.loadError.set(false);
        },
      });
  }

  protected create(): void {
    this.submitting.set(true);
    this.errors.set([]);
    this.takeoutsService.createTakeout({ service: this.service }).subscribe({
      next: () => {
        this.submitting.set(false);
        this.reload();
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.errors.set(toErrorMessages(error, this.t().services.exports.createFailed));
      },
    });
  }

  protected download(takeout: TakeoutResponse): void {
    this.downloading.set(takeout.id);
    this.errors.set([]);
    this.takeoutsService.downloadTakeout(takeout.id, undefined, 'response').subscribe({
      next: (response: HttpResponse<Blob>) => {
        this.downloading.set(null);
        saveBlob(response, `takeout-${takeout.resourceId}.zip`);
      },
      error: (error: HttpErrorResponse) => {
        this.downloading.set(null);
        // the response body of a blob request is a Blob, so the backend's error
        // messages cannot be read out of it - the status is all there is to go on
        this.errors.set([
          { code: 'DOWNLOAD_FAILED', field: '', message: this.downloadMessage(error.status) },
        ]);
        this.reload();
      },
    });
  }

  protected size(takeout: TakeoutResponse): string {
    // absent while the export is still running, and json carries that as null rather
    // than an omitted field, so `== null` is the check that catches both
    return takeout.sizeBytes == null ? '-' : formatBytes(takeout.sizeBytes);
  }

  protected isFinished(takeout: TakeoutResponse): boolean {
    return takeout.status === 'finished';
  }

  private downloadMessage(status: number): string {
    const messages = this.t().services.exports;
    switch (status) {
      case 409:
        return messages.notFinished;
      case 410:
        return messages.gone;
      case 404:
        return messages.notFound;
      default:
        return messages.downloadFailed;
    }
  }

  private list() {
    return this.takeoutsService.listTakeouts(this.service);
  }

  private reload(): void {
    this.list().subscribe({
      next: (takeouts) => {
        this.takeouts.set(takeouts);
        this.loadError.set(false);
      },
      error: () => this.loadError.set(true),
    });
  }
}
