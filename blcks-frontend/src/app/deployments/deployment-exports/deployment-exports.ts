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
import { catchError, EMPTY, filter, switchMap, timer } from 'rxjs';

import {
  DeploymentsControllerService,
  ErrorMessageResponse,
  TakeoutResponse,
  TakeoutsControllerService,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { ServiceEnvironment, serviceEnvironments } from '../../services/service-environments';
import {
  formatBytes,
  LocalDateTimePipe,
  MenuKeyboard,
  saveBlob,
  StatusColorPipe,
  StatusLabelPipe,
} from '../../shared';

/** Statuses an export still moves out of on its own. */
const PENDING = ['created', 'running'];

const POLL_INTERVAL_MS = 5000;

/**
 * Whose archives are listed, and what a new one is taken of. A deployment page names the
 * deployment it is about; a service page names the service and lets the reader pick the
 * environment, because a service runs in more than one at once and each of those holds its
 * own data.
 */
export type ExportsSource =
  | { readonly kind: 'deployment'; readonly deploymentId: string }
  | { readonly kind: 'service'; readonly serviceId: string };

/**
 * The "Exports" tab: request a takeout of what a service holds, and download the archive once
 * it is ready. Producing one is asynchronous, so the table refreshes itself while an export is
 * on its way.
 *
 * Nothing here is specific to a service type - a takeout is requested, polled and downloaded
 * through the same endpoints whatever produced it, and only [description] says what a tenant is
 * exporting.
 *
 * What differs is [source]. A deployment page lists that one rollout's archives and exports it
 * again; a service page lists every archive the service ever produced - a redeploy does not hide
 * the older ones - and names the environment each came from in its own column. Because that list
 * spans environments while an export is always of one, the environment is asked for by the button
 * itself: its menu names the environments the service runs in, and choosing one is what starts
 * the export. The table below keeps the whole history in view, unfiltered by that choice - a
 * control standing beside the button would read as filtering it.
 */
@Component({
  selector: 'blcks-deployment-exports',
  imports: [FormErrors, LocalDateTimePipe, MenuKeyboard, StatusColorPipe, StatusLabelPipe],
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

  /** The environments a service source runs in; a deployment source leaves it empty. */
  protected readonly environments = signal<ServiceEnvironment[]>([]);
  protected readonly selectedEnvironment = signal<string | null>(null);

  /** Whether the button's environment menu is open. */
  protected readonly menuOpen = signal(false);

  /** The menu's own element, so a click anywhere else closes it. */
  private readonly menu = viewChild<ElementRef<HTMLElement>>('exportMenu');
  /** Set once a service source answered either way, so the notice waits for it. */
  private readonly environmentsLoaded = signal(false);

  protected readonly takeouts = signal<TakeoutResponse[]>([]);
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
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
  protected readonly notDeployed = computed(
    () => this.environmentsLoaded() && this.environments().length === 0,
  );

  /** The deployment a new export is taken of: the one named, or the one running in the choice. */
  private readonly targetDeployment = computed(() => {
    const source = this.source();
    return source.kind === 'deployment'
      ? source.deploymentId
      : (this.environments().find(
          (environment) => environment.environmentId === this.selectedEnvironment(),
        )?.deploymentId ?? null);
  });

  /**
   * Whether the deployment about to be exported already has an export on its way, which is
   * what withdraws the button. A deployment holds one export slot at a time, so a service
   * page reads this for the deployment it would export next rather than across the whole
   * list - an export running in one environment must not block requesting one in another.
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
    // deliberately not the shared poll(): it would keep asking forever, and an export
    // reaches a terminal status within minutes while this tab may stay open for hours.
    // A failed tick is reported and swallowed - an error would end the polling for good.
    timer(POLL_INTERVAL_MS, POLL_INTERVAL_MS)
      .pipe(
        filter(() => this.anyPending()),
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

  /** Not the constructor: an input is only set once the component is initialised. */
  ngOnInit(): void {
    const source = this.source();
    if (source.kind === 'service') {
      // read alongside the list rather than before it: the archives are the tab's subject
      // and do not depend on the answer, only the picker and the button do
      serviceEnvironments(this.deploymentsService, source.serviceId).subscribe({
        next: (environments) => {
          this.environments.set(environments);
          this.selectedEnvironment.set(environments[0]?.environmentId ?? null);
          this.environmentsLoaded.set(true);
        },
        error: () => {
          this.environmentsLoaded.set(true);
          this.loadError.set(true);
        },
      });
    }
    this.reload();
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
    this.selectedEnvironment.set(environment.environmentId);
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

  private list() {
    const source = this.source();
    return source.kind === 'deployment'
      ? this.takeoutsService.listTakeouts(undefined, source.deploymentId)
      : this.takeoutsService.listTakeouts(source.serviceId);
  }

  private reload(): void {
    this.list().subscribe({
      next: (takeouts) => {
        this.takeouts.set(takeouts);
        this.loadError.set(false);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }
}
