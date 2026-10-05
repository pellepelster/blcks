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

  readonly service = input<string | null>(null);

  readonly environment = input<string | null>(null);

  protected readonly info = signal<ConnectInfoResponse | null>(null);
  protected readonly infoLoading = signal(true);
  protected readonly infoError = signal(false);

  private readonly serviceId = computed(
    () => this.service() ?? this.route.snapshot.paramMap.get('id')!,
  );

  protected readonly devices = signal<ConnectDeviceResponse[]>([]);
  protected readonly devicesLoading = signal(false);
  protected readonly devicesError = signal(false);

  protected readonly pendingRemoval = signal<ConnectDeviceResponse | null>(null);

  protected readonly removing = signal(false);

  protected readonly removeErrors = signal<ErrorMessageResponse[]>([]);

  protected readonly removeTitle = computed(() =>
    this.translations.format(this.t().services.connect.devices.removeTitle, {
      device: this.pendingRemoval()?.name ?? '',
    }),
  );

  protected readonly connectable = computed(() => this.info()?.connectable ?? false);

  protected readonly choice = new ServiceEnvironmentChoice();

  protected readonly selectedEnvironment = this.choice.selected;

  protected readonly needsEnvironment = computed(
    () => this.environment() !== null || (this.info()?.environments.length ?? 0) > 1,
  );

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
    effect(() => this.choice.fix(this.environment()));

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
