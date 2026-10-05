import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import {
  ArtifactConfigurationOption,
  ArtifactResponse,
  ArtifactsControllerService,
} from '../../api';
import { ErrorMessageResponse } from '../../api';
import { FormErrors, GENERAL_ERROR_CODE, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { formatBytes } from '../../shared/format';
import { WHOLE_LIST_PAGE_SIZE } from '../../shared/paged-list/paged-list';
import { DynamicFormModel } from '../dynamic-form-model';
import { FieldShell } from '../field-shell/field-shell';
import { optionTitle } from '../wizard-form';

@Component({
  selector: 'blcks-artifact-upload',
  imports: [ReactiveFormsModule, FieldShell, FormErrors],
  templateUrl: './artifact-upload.html',
})
export class ArtifactUpload implements OnInit {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly artifacts = inject(ArtifactsControllerService);
  private readonly formModel = inject(DynamicFormModel, { optional: true });

  readonly option = input.required<ArtifactConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly generations = signal<ArtifactResponse[]>([]);
  protected readonly uploading = signal(false);
  protected readonly loadFailed = signal(false);
  protected readonly loading = signal(true);
  protected readonly uploadErrors = signal<ErrorMessageResponse[]>([]);

  protected readonly serviceId = computed(() => this.formModel?.serviceId() ?? '');

  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.option().attribute),
  );

  protected readonly id = `app-artifact-${nextId++}`;

  ngOnInit(): void {
    this.load();
  }

  protected readonly label = computed(() => optionTitle(this.option()));

  protected current(): ArtifactResponse | undefined {
    const selected = this.control().value;
    return selected ? this.generations().find((artifact) => artifact.id === selected) : undefined;
  }

  protected upload(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) {
      return;
    }
    input.value = '';

    const refused = this.refuse(file);
    if (refused) {
      this.uploadErrors.set([{ code: GENERAL_ERROR_CODE, field: '', message: refused }]);
      return;
    }

    this.uploadErrors.set([]);
    this.uploading.set(true);
    this.artifacts
      .uploadServiceArtifact(this.serviceId(), this.option().artifactType, file)
      .subscribe({
        next: (artifact) => {
          this.uploading.set(false);
          this.generations.set([artifact, ...this.generations()]);
          this.control().setValue(artifact.id);
          this.control().markAsDirty();
        },
        error: (error: HttpErrorResponse) => {
          this.uploading.set(false);
          this.uploadErrors.set(toErrorMessages(error, this.t().dynamicForm.artifact.uploadFailed));
        },
      });
  }

  private refuse(file: File): string {
    const max = this.option().maxSizeBytes;
    if (max !== undefined && file.size > max) {
      return this.translations.format(this.t().dynamicForm.artifact.tooLarge, {
        size: formatBytes(max),
      });
    }
    const accept = this.option().accept;
    const name = file.name.toLowerCase();
    const suffixes = accept?.split(',').map((suffix) => suffix.trim()) ?? [];
    if (accept && !suffixes.some((suffix) => name.endsWith(suffix.toLowerCase()))) {
      return this.translations.format(this.t().dynamicForm.artifact.wrongType, {
        accept: suffixes.join(', '),
      });
    }
    return '';
  }

  protected generationLabel(artifact: ArtifactResponse): string {
    return this.translations.format(this.t().dynamicForm.artifact.generation, {
      generation: artifact.generation,
    });
  }

  protected size(artifact: ArtifactResponse): string {
    return formatBytes(artifact.sizeBytes);
  }

  private load(): void {
    if (!this.serviceId()) {
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    this.artifacts
      .listServiceArtifacts(this.serviceId(), this.option().artifactType, 0, WHOLE_LIST_PAGE_SIZE)
      .subscribe({
        next: ({ items: artifacts }) => {
          this.generations.set(artifacts);
          this.loading.set(false);
        },
        error: () => {
          this.loadFailed.set(true);
          this.loading.set(false);
        },
      });
  }
}

let nextId = 0;
