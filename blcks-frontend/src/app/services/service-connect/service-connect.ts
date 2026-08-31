import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { ConnectControllerService, ConnectDeviceResponse, ConnectInfoResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton, load, LocalDateTimePipe } from '../../shared';

/**
 * The "Connect" tab a service type's view hosts: how to reach a service that listens only on its
 * own machine, and which machines are allowed to.
 *
 * The page hands out a command rather than a connection. A tunnel is opened by the CLI with a key
 * it makes and keeps on the machine it runs on, so the browser has nothing to enrol and nothing to
 * connect with - what the console can do is say what to type, and show which devices are already
 * enrolled so one can be taken away again.
 *
 * A service type that exports no ports (`pages`, which serves through the ingress and owns no
 * machine) says so instead of offering a command that would fail.
 */
@Component({
  selector: 'blcks-service-connect',
  imports: [CopyButton, LocalDateTimePipe],
  templateUrl: './service-connect.html',
})
export class ServiceConnect {
  protected readonly t = inject(Translations).messages;

  private readonly connectService = inject(ConnectControllerService);
  private readonly serviceId = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly info = signal<ConnectInfoResponse | null>(null);
  protected readonly infoLoading = signal(false);
  protected readonly infoError = signal(false);

  protected readonly devices = signal<ConnectDeviceResponse[]>([]);
  protected readonly devicesLoading = signal(false);
  protected readonly devicesError = signal(false);

  /** The device being removed, so only its own row shows the action as busy. */
  protected readonly removing = signal<string | null>(null);

  protected readonly connectable = computed(() => this.info()?.connectable ?? false);

  /**
   * The command to run, with the environment named only when the service runs in more than one -
   * which is exactly when the CLI would refuse to guess.
   */
  protected readonly command = computed(() => {
    const info = this.info();
    if (!info) {
      return '';
    }

    const environments = info.environments;
    const environment = environments.length > 1 ? ` --environment ${environments[0].name}` : '';
    return `blcks connect${environment} ${info.serviceName}`;
  });

  constructor() {
    load(this.connectService.getServiceConnectInfo(this.serviceId), {
      loading: this.infoLoading,
      error: this.infoError,
      value: this.info,
    });

    this.loadDevices();
  }

  protected remove(device: ConnectDeviceResponse): void {
    this.removing.set(device.id);
    this.connectService.deleteConnectDevice(device.id).subscribe({
      next: () => {
        this.removing.set(null);
        this.loadDevices();
      },
      error: () => {
        this.removing.set(null);
        this.devicesError.set(true);
      },
    });
  }

  private loadDevices(): void {
    load(this.connectService.listConnectDevices(), {
      loading: this.devicesLoading,
      error: this.devicesError,
      value: this.devices,
    });
  }
}
