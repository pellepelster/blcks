import { Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { ErrorMessageResponse, ServersControllerService, ServerTypeResponse } from '../../api';
import { Input } from '../../dynamic-form/input/input';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import { FailedImages, formatDisk, formatMemory, load } from '../../shared';

interface ProviderGroup {
  providerType: string;
  serverTypes: ServerTypeResponse[];
}

@Component({
  selector: 'blcks-server-add',
  imports: [RouterLink, ReactiveFormsModule, PageHeader, FormErrors, Input],
  templateUrl: './server-add.html',
  styleUrl: './server-add.css',
})
export class ServerAdd {
  protected readonly t = inject(Translations).messages;

  private readonly serverService = inject(ServersControllerService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', Validators.required],
  });

  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly selected = signal<ServerTypeResponse | null>(null);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly serverTypes = signal<ServerTypeResponse[]>([]);
  protected readonly logos = new FailedImages();

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  protected readonly groups = computed<ProviderGroup[]>(() => {
    const byProvider = new Map<string, ServerTypeResponse[]>();
    for (const serverType of this.serverTypes()) {
      const group = byProvider.get(serverType.providerType) ?? [];
      group.push(serverType);
      byProvider.set(serverType.providerType, group);
    }
    return [...byProvider.entries()]
      .map(([providerType, serverTypes]) => ({ providerType, serverTypes }))
      .sort((a, b) => a.providerType.localeCompare(b.providerType));
  });

  constructor() {
    load(this.serverService.listServerTypes(), {
      loading: this.loading,
      error: this.loadError,
      value: this.serverTypes,
    });
  }

  protected logoUrl(providerType: string): string {
    return `providers/${providerType}.png`;
  }

  protected select(serverType: ServerTypeResponse): void {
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
