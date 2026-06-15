import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { ServiceControllerService, ServiceResponse } from '../../api';

type ListResult = { services: ServiceResponse[]; error: boolean };

@Component({
  selector: 'app-service-list',
  imports: [RouterLink],
  templateUrl: './service-list.html',
  styleUrl: './service-list.css',
})
export class ServiceList {
  private readonly serviceService = inject(ServiceControllerService);

  private readonly result = toSignal(
    this.serviceService.list().pipe(
      map((services): ListResult => ({ services, error: false })),
      catchError(() => of<ListResult>({ services: [], error: true })),
    ),
    { initialValue: undefined },
  );

  protected readonly loading = computed(() => this.result() === undefined);
  protected readonly error = computed(() => this.result()?.error ?? false);
  protected readonly services = computed(() => this.result()?.services ?? []);
}
