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

/** Statuses an export still moves out of on its own. */
const PENDING = ['created', 'running'];

const POLL_INTERVAL_MS = 5000;

/** How many archives one page holds. */
const PAGE_SIZE = 25;

/**
 * Whose archives are listed, and what a new one is taken of. A deployment page names the deployment
 * it is about; a service page names the service and lets the reader pick the environment, because a
 * service runs in more than one at once and each holds its own data.
 */
export type ExportsSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

/**
 * The "Exports" tab: request a takeout of what a service holds, and download the archive once it is
 * ready. Producing one is asynchronous, so the table refreshes itself while an export runs.
 *
 * Nothing here is specific to a service type: a takeout is requested, polled and downloaded through
 * the same endpoints whatever produced it, and only [description] says what is exported.
 *
 * [source] is what differs. A deployment page lists that deployment's archives and exports it
 * again; a service page lists every archive the service produced and names the environment each
 * came from. That list spans environments while an export is of one, so the button's own menu asks
 * for the environment, and the table keeps the whole history in view.
 */
@Component({
  selector: 'blcks-deployment-exports',
  imports: [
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
  /** What this type's archive holds, in one sentence: the only copy on the tab that differs. */
  readonly description = input.required<string>();

  readonly source = input.required<ExportsSource>();

  protected readonly t = inject(Translations).messages;

  private readonly takeoutsService = inject(TakeoutsControllerService);
  private readonly deploymentsService = inject(DeploymentsControllerService);

  /** The environments a service source runs in and the one picked; a deployment source leaves it alone. */
  protected readonly choice = new ServiceEnvironmentChoice();

  /** Whether the button's environment menu is open. */
  protected readonly menuOpen = signal(false);

  /** The menu's own element, so a click anywhere else closes it. */
  private readonly menu = viewChild<ElementRef<HTMLElement>>('exportMenu');

  /**
   * The archives of this source, newest first, a page at a time. Read once and then on demand:
   * the timer below refreshes it only while an export is still on its way.
   */
  protected readonly exports = pagedList(
    (page, pageSize) => {
      const source = this.source();
      return source.kind === 'deployment'
        ? this.takeoutsService.listTakeouts(undefined, source.deploymentId, page, pageSize)
        : this.takeoutsService.listTakeouts(source.serviceId, undefined, page, pageSize);
    },
    // The request names [source], an input, so the first read waits for `ngOnInit`.
    { pageSize: PAGE_SIZE, autoRead: false },
  );

  protected readonly takeouts = this.exports.items;
  protected readonly submitting = signal(false);
  /** Id of the export currently being fetched, so only its own button waits. */
  protected readonly downloading = signal<string | null>(null);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  /** Only a service source spans environments, so only its list has one to name. */
  protected readonly showsEnvironment = computed(() => this.source().kind === 'service');

  /**
   * A service with nothing running has nothing to take an export of. Its older archives are
   * still listed and still downloadable, so this only withdraws the button.
   */
  protected readonly notDeployed = this.choice.none;

  /** The deployment a new export is taken of: the one named, or the one running in the choice. */
  private readonly targetDeployment = computed(() => {
    const source = this.source();
    return source.kind === 'deployment' ? source.deploymentId : this.choice.selectedDeployment();
  });

  /**
   * Whether the deployment about to be exported already has an export running, which withdraws the
   * button. A deployment holds one export slot, so a service page reads this for the deployment it
   * would export next: an export in one environment must not block one in another.
   */
  protected readonly pending = computed(() =>
    this.takeouts().some(
      (takeout) =>
        PENDING.includes(takeout.status) && takeout.deployment === this.targetDeployment(),
    ),
  );

  /** Whether there is a deployment to export at all; false while a service source still reads. */
  protected readonly hasTarget = computed(() => this.targetDeployment() !== null);

  /** Any export still on its way, in whichever environment: what keeps the table refreshing. */
  private readonly anyPending = computed(() =>
    this.takeouts().some((takeout) => PENDING.includes(takeout.status)),
  );

  constructor() {
    // deliberately not pagedList's own pollMs: it would keep asking forever, and an export
    // reaches a terminal status within minutes while this tab may stay open for hours. The
    // paged list reports a failed refresh itself, so one bad tick does not end the timer.
    timer(POLL_INTERVAL_MS, POLL_INTERVAL_MS)
      .pipe(
        filter(() => this.anyPending()),
        takeUntilDestroyed(),
      )
      .subscribe(() => this.exports.refresh());
  }

  /** Not the constructor: an input is only set once the component is initialised. */
  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'service') {
      // Read alongside the list rather than before it: the archives are the tab's subject and do
      // not depend on the answer, only the picker and the button do. A failed read only withdraws
      // the export button; the archive list carries its own error state.
      this.choice.read(this.deploymentsService, source.serviceId).subscribe({
        error: () => undefined,
      });
    }

    // The inputs are in, so the archives can be asked for.
    this.exports.refresh();
  }

  protected toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  protected closeMenu(): void {
    this.menuOpen.set(false);
  }

  /** A click outside the menu closes it; one inside is the menu's own business. */
  protected onDocumentClick(event: Event): void {
    const element = this.menu()?.nativeElement;
    if (element && !element.contains(event.target as Node)) {
      this.closeMenu();
    }
  }

  /**
   * Whether that environment's deployment already has an export on its way. A deployment holds
   * one export slot at a time, so this withdraws the one entry rather than the whole menu - an
   * export running in one environment must not block requesting one in another.
   */
  protected isPending(environment: ServiceEnvironment): boolean {
    return this.takeouts().some(
      (takeout) =>
        PENDING.includes(takeout.status) && takeout.deployment === environment.deploymentId,
    );
  }

  /**
   * Choosing an environment is what starts the export: another environment is another machine's
   * data, and so another export slot. The list below stays the service's whole history.
   */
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
    // always the deployment, never the service: a service page resolved its environment
    // choice to one, so the export is of the environment on screen rather than of
    // whichever deployment happened to roll out last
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

  /**
   * Reads the page shown again. A new export lands on the first page, which is where a reader who
   * just asked for one is, so this does not move them.
   */
  private reload(): void {
    this.exports.refresh();
  }
}
