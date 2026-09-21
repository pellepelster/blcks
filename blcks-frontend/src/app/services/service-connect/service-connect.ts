import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';

import {
  ConnectControllerService,
  ConnectDeviceResponse,
  ConnectInfoResponse,
  ErrorMessageResponse,
} from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import {
  CopyButton,
  load,
  loadOn,
  LocalDateTimePipe,
  Modal,
  RequestState,
  WHOLE_LIST_PAGE_SIZE,
} from '../../shared';
import { EnvironmentScope } from '../environment-picker/environment-scope';
import { ServiceEnvironmentChoice } from '../service-environments';

/**
 * The "Connect" tab a service type's view hosts: how to reach a service that listens on its own
 * server alone, and which machines may.
 *
 * The page hands out a command rather than a connection. The CLI opens a tunnel with a key it makes
 * and keeps on its own machine, so the browser has nothing to enrol. What the console can do is say
 * what to type and show which devices are enrolled.
 *
 * A type that exports no ports, such as `pages`, says so instead of offering a command that fails.
 *
 * A service's own view reaches it through the route; a deployment's view hands it the service and
 * the one environment the deployment runs in, as its log and metrics tabs do.
 *
 * Removing a device is the one write here, and it is not undone by the console: the row's
 * "Remove..." opens a confirmation that names the device, and nothing is sent until the reader
 * confirms.
 */
@Component({
  selector: 'blcks-service-connect',
  imports: [CopyButton, LocalDateTimePipe, EnvironmentScope, RequestState, FormErrors, Modal],
  templateUrl: './service-connect.html',
})
export class ServiceConnect {
  protected readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly connectService = inject(ConnectControllerService);
  private readonly route = inject(ActivatedRoute);

  /** The service to connect to; the route names it where a service's own view hosts this. */
  readonly service = input<string | null>(null);

  /**
   * The one environment this is about, for a host that has already chosen it - a deployment runs
   * in exactly one, and its page says which. Left null, the reader picks between the environments
   * the service runs in.
   */
  readonly environment = input<string | null>(null);

  protected readonly info = signal<ConnectInfoResponse | null>(null);
  protected readonly infoLoading = signal(true);
  protected readonly infoError = signal(false);

  /**
   * Whose connect info is read: the host's service, else the one the route names. A signal
   * rather than a value read once, so a host that hands the service over after its own read
   * lands - a deployment's tab - is followed rather than missed.
   */
  private readonly serviceId = computed(
    () => this.service() ?? this.route.snapshot.paramMap.get('id')!,
  );

  protected readonly devices = signal<ConnectDeviceResponse[]>([]);
  protected readonly devicesLoading = signal(false);
  protected readonly devicesError = signal(false);

  /** The device the confirmation asks about; null while no dialog is open. */
  protected readonly pendingRemoval = signal<ConnectDeviceResponse | null>(null);

  /** A removal is on its way; the dialog neither closes nor sends a second one meanwhile. */
  protected readonly removing = signal(false);

  /**
   * Why a removal was refused, in the backend's words. Its own signal rather than
   * {@link devicesError}, which belongs to the read: a failed delete must not replace the list the
   * reader is looking at with the message for a list that could not be loaded. Shown inside the
   * dialog, which stays open so the reader can try again or give up.
   */
  protected readonly removeErrors = signal<ErrorMessageResponse[]>([]);

  protected readonly removeTitle = computed(() =>
    this.translations.format(this.t().services.connect.devices.removeTitle, {
      device: this.pendingRemoval()?.name ?? '',
    }),
  );

  protected readonly connectable = computed(() => this.info()?.connectable ?? false);

  /**
   * Which environment this is about. The connect info carries the environments rather than the
   * deployments endpoint, so the choice is given them rather than reading them itself.
   */
  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly selectedEnvironment = this.choice.selected;

  /** More than one environment is exactly when the CLI refuses to guess, so it is named. */
  protected readonly needsEnvironment = computed(
    () => this.environment() !== null || (this.info()?.environments.length ?? 0) > 1,
  );

  /**
   * The command to run. A service that runs in more than one environment has the chosen one
   * named on the command, because the CLI would otherwise refuse to guess between them.
   */
  protected readonly command = computed(() => {
    const info = this.info();
    if (!info) {
      return '';
    }

    const chosen = info.environments.find(
      (environment) => environment.id === this.selectedEnvironment(),
    );
    const environment = this.needsEnvironment() && chosen ? ` --environment ${chosen.name}` : '';
    return `blcks-cli connect${environment} ${info.serviceName}`;
  });

  constructor() {
    // the host's environment, where there is one: then nothing is picked and nothing is offered
    effect(() => this.choice.fix(this.environment()));

    // the environments the connect info answered with, which is the list to pick between
    effect(() =>
      this.choice.set(
        (this.info()?.environments ?? []).map((environment) => ({
          deploymentId: null,
          environmentId: environment.id,
          environmentName: environment.name,
          deployed: true,
        })),
      ),
    );

    // loadOn drops the read before it: a service handed over late replaces whatever the route's
    // id was read for, and the later answer is the one on screen
    loadOn(this.serviceId, (id) => this.connectService.getServiceConnectInfo(id), {
      loading: this.infoLoading,
      error: this.infoError,
      value: this.info,
    });

    this.loadDevices();
  }

  protected askRemove(device: ConnectDeviceResponse): void {
    this.removeErrors.set([]);
    this.pendingRemoval.set(device);
  }

  protected closeRemove(): void {
    if (this.removing()) {
      return;
    }
    this.pendingRemoval.set(null);
  }

  protected remove(): void {
    const device = this.pendingRemoval();
    if (!device || this.removing()) {
      return;
    }

    this.removing.set(true);
    this.removeErrors.set([]);
    this.connectService.deleteConnectDevice(device.id).subscribe({
      next: () => {
        this.removing.set(false);
        this.pendingRemoval.set(null);
        this.loadDevices();
      },
      error: (error: HttpErrorResponse) => {
        this.removing.set(false);
        this.removeErrors.set(
          toErrorMessages(error, this.t().services.connect.devices.removeFailed),
        );
      },
    });
  }

  /**
   * The enrolled devices. A tenant enrolls a device per machine it connects from, so the whole
   * list is read rather than paged; past the largest page the backend serves, the first page is
   * shown.
   */
  private loadDevices(): void {
    load(
      this.connectService
        .listConnectDevices(0, WHOLE_LIST_PAGE_SIZE)
        .pipe(map((page) => page.items)),
      {
        loading: this.devicesLoading,
        error: this.devicesError,
        value: this.devices,
      },
    );
  }
}
