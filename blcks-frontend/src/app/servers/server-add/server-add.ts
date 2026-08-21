import { Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServersControllerService, ServerTypeResponse } from '../../api';
import { Input } from '../../dynamic-form/input/input';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  formatDisk,
  formatMemory,
  loaded,
  ServerTypePicker,
  type ServerTypeOption,
} from '../../shared';

@Component({
  selector: 'blcks-server-add',
  imports: [RouterLink, ReactiveFormsModule, PageHeader, FormErrors, Input, ServerTypePicker],
  templateUrl: './server-add.html',
})
export class ServerAdd {
  protected readonly t = inject(Translations).messages;

  private readonly serverService = inject(ServersControllerService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', Validators.required],
  });

  protected readonly selected = signal<ServerTypeOption | null>(null);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly serverTypesLoad = loaded<ServerTypeResponse[]>(
    this.serverService.listServerTypes(),
    [],
  );
  protected readonly loading = this.serverTypesLoad.loading;
  protected readonly loadError = this.serverTypesLoad.error;
  protected readonly serverTypes = this.serverTypesLoad.value;

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  protected select(serverType: ServerTypeOption): void {
    this.selected.set(serverType);
  }

  protected cancel(): void {
    if (this.submitting()) {
      return;
    }
    this.selected.set(null);
    this.form.reset();
  }

  protected confirm(): void {
    const serverType = this.selected();
    if (!serverType || this.submitting()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    this.serverService
      .createServer({ name: this.form.getRawValue().name, serverType: serverType.name })
      .subscribe({
        next: () => this.router.navigate(['/servers']),
        error: (error: HttpErrorResponse) => {
          this.errors.set(toErrorMessages(error, this.t().servers.add.failed));
          this.submitting.set(false);
          this.selected.set(null);
        },
      });
  }
}
