import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  OnInit,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { filter, timer } from 'rxjs';

import {
  DeploymentsControllerService,
  ErrorMessageResponse,
  TakeoutResponse,
  TakeoutsControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { EnvironmentScope } from '../../services/environment-picker/environment-scope';
import { ServiceEnvironment, ServiceEnvironmentChoice } from '../../services/service-environments';
import {
  formatBytes,
  LocalDateTimePipe,
  MenuKeyboard,
  pagedList,
  Paginator,
  RequestState,
  saveBlob,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

const PENDING = ['created', 'running'];

const POLL_INTERVAL_MS = 5000;

const PAGE_SIZE = 25;

export type ExportsSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

@Component({
  selector: 'blcks-deployment-exports',
  imports: [
    EnvironmentScope,
    FormErrors,
    LocalDateTimePipe,
    MenuKeyboard,
    Paginator,
    RequestState,
    StatusColorPipe,
    StatusLabelPipe,
  ],
  templateUrl: './deployment-exports.html',
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'closeMenu()',
  },
})
export class DeploymentExports implements OnInit {
  readonly source = input.required<ExportsSource>();

  protected readonly t = inject(Translations).messages;

  private readonly takeoutsService = inject(TakeoutsControllerService);
  private readonly deploymentsService = inject(DeploymentsControllerService);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly menuOpen = signal(false);

  private readonly menu = viewChild<ElementRef<HTMLElement>>('exportMenu');

  protected readonly exports = pagedList(
    (page, pageSize) => {
      const source = this.source();
      return source.kind === 'deployment'
        ? this.takeoutsService.listTakeouts(
            undefined,
            source.deploymentId,
            undefined,
            page,
            pageSize,
          )
        : this.takeoutsService.listTakeouts(
            source.serviceId,
            undefined,
            this.choice.picked() ?? undefined,
            page,
            pageSize,
          );
    },
    { pageSize: PAGE_SIZE, autoRead: false },
  );

  protected readonly takeouts = this.exports.items;
  protected readonly submitting = signal(false);
  protected readonly downloading = signal<string | null>(null);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly notDeployed = this.choice.none;

  protected readonly picksEnvironment = computed(() => this.source().kind === 'service');

  private readonly targetDeployment = computed(() => {
    const source = this.source();
    return source.kind === 'deployment' ? source.deploymentId : this.choice.selectedDeployment();
  });

  protected readonly pending = computed(() =>
    this.takeouts().some(
      (takeout) =>
        PENDING.includes(takeout.status) && takeout.deployment === this.targetDeployment(),
    ),
  );

  protected readonly hasTarget = computed(() => this.targetDeployment() !== null);

  private readonly anyPending = computed(() =>
    this.takeouts().some((takeout) => PENDING.includes(takeout.status)),
  );

  constructor() {
    timer(POLL_INTERVAL_MS, POLL_INTERVAL_MS)
      .pipe(
        filter(() => this.anyPending()),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.exports.refresh());
  }

  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'deployment') {
      this.exports.refresh();
      return;
    }

    this.choice.read(this.deploymentsService, source.serviceId).subscribe({
      next: () => this.exports.refresh(),
      error: () => this.exports.refresh(),
    });
  }

  protected onEnvironmentChange(): void {
    this.exports.refresh();
  }

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }

  protected onDocumentClick(event: Event): void {
    const element = this.menu()?.nativeElement;
    if (element && !element.contains(event.target as Node)) {
      this.closeMenu();
    }
  }

  protected isPending(environment: ServiceEnvironment): boolean {
    return this.takeouts().some(
      (takeout) =>
        PENDING.includes(takeout.status) && takeout.deployment === environment.deploymentId,
    );
  }

  protected createFor(environment: ServiceEnvironment): void {
    this.choice.picked.set(environment.environmentId);
    this.closeMenu();
    this.create();
  }

  protected create(): void {
    const deployment = this.targetDeployment();
    if (deployment === null) {
      return;
    }
    this.submitting.set(true);
    this.errors.set([]);
    this.takeoutsService.createTakeout({ deployment }).subscribe({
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
        this.errors.set([
          { code: 'DOWNLOAD_FAILED', field: '', message: this.downloadMessage(error.status) },
        ]);
        this.reload();
      },
    });
  }

  protected size(takeout: TakeoutResponse): string {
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

  private reload(): void {
    this.exports.refresh();
  }
}
