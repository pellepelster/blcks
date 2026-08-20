import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import {
  ArtifactConfigurationOption,
  ArtifactResponse,
  ArtifactsControllerService,
} from '../../api';
import { ErrorMessageResponse } from '../../api';
import { Translations } from '../../i18n';
import { DynamicFormModel } from '../dynamic-form-model';
import { FieldShell } from '../field-shell/field-shell';

/**
 * Control for an `artifact` option: the files stored for the edited service, and which of
 * them it runs.
 *
 * Picking a file uploads it straight away - an upload is its own act, stored as a new
 * generation beside the previous ones - while the bound control only holds the id of the
 * generation the service should use. Saving the form is therefore what switches over, and
 * an earlier generation can be picked again from the list.
 *
 * Needs the service to exist, so it is only ever rendered in an editor; without a service
 * id it says so rather than offering an upload with nowhere to go.
 */
@Component({
  selector: 'blcks-artifact-upload',
  imports: [ReactiveFormsModule, FieldShell],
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
  /** Client-side refusal (too large, wrong type) or a failed upload. */
  protected readonly uploadError = signal('');

  protected readonly serviceId = computed(() => this.formModel?.serviceId() ?? '');

  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.option().attribute),
  );

  protected readonly id = `app-artifact-${nextId++}`;

  /** The list is loaded once per service; an upload prepends its result rather than refetching. */
  ngOnInit(): void {
    this.load();
  }

  protected label(): string {
    return this.option().title || this.option().attribute;
  }

  protected select(event: Event): void {
    this.control().setValue((event.target as HTMLSelectElement).value);
    this.control().markAsDirty();
  }

  protected upload(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) {
      return;
    }
    // the picker is reset either way, so choosing the same file again re-triggers a change
    input.value = '';

    const refused = this.refuse(file);
    if (refused) {
      this.uploadError.set(refused);
      return;
    }

    this.uploadError.set('');
    this.uploading.set(true);
    this.artifacts
      .uploadServiceArtifact(this.serviceId(), this.option().artifactType, file)
      .subscribe({
        next: (artifact) => {
          this.uploading.set(false);
          // the new generation becomes the selection, but only saving the form applies it
          this.generations.set([artifact, ...this.generations()]);
          this.control().setValue(artifact.id);
          this.control().markAsDirty();
        },
        error: () => {
          this.uploading.set(false);
          this.uploadError.set(this.t().dynamicForm.artifact.uploadFailed);
        },
      });
  }

  /** Why the file cannot be uploaded, or an empty string when it can. */
  private refuse(file: File): string {
    const max = this.option().maxSizeBytes;
    if (max !== undefined && file.size > max) {
      return this.translations.format(this.t().dynamicForm.artifact.tooLarge, {
        size: formatSize(max),
      });
    }
    const accept = this.option().accept;
    if (accept && !accept.split(',').some((suffix) => file.name.endsWith(suffix.trim()))) {
      return this.translations.format(this.t().dynamicForm.artifact.wrongType, { accept });
    }
    return '';
  }

  protected generationLabel(artifact: ArtifactResponse): string {
    return this.translations.format(this.t().dynamicForm.artifact.generation, {
      generation: artifact.generation,
    });
  }

  protected size(artifact: ArtifactResponse): string {
    return formatSize(artifact.sizeBytes);
  }

  private load(): void {
    if (!this.serviceId()) {
      return;
    }
    this.artifacts.listServiceArtifacts(this.serviceId(), this.option().artifactType).subscribe({
      next: (artifacts) => this.generations.set(artifacts),
      error: () => this.loadFailed.set(true),
    });
  }
}

let nextId = 0;

/** Sizes are jars, so binary units with one decimal read better than raw bytes. */
function formatSize(bytes: number): string {
  const units = ['B', 'KiB', 'MiB', 'GiB'];
  let size = bytes;
  let unit = 0;
  while (size >= 1024 && unit < units.length - 1) {
    size /= 1024;
    unit++;
  }
  return `${unit === 0 ? size : size.toFixed(1)} ${units[unit]}`;
}
