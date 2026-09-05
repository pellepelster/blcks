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
import { optionTitle } from '../wizard-form';

/**
 * Control for an `artifact` option: the file the edited service runs.
 *
 * Picking a file uploads it straight away - an upload is its own act, stored as a new
 * generation beside the previous ones - while the bound control only holds the id of the
 * generation the service should use. Saving the form is therefore what switches over, by
 * writing a new service configuration version that names the new file.
 *
 * There is deliberately no generation picker. The artifact is one value inside the service's
 * versioned configuration, so a service version already determines which file it runs along
 * with the settings it was saved with; rolling back means deploying an earlier service
 * version, not re-selecting a file here. Generations still exist underneath - one immutable
 * blob per upload, so a deployment keeps resolving to the bytes it rolled out - but they are
 * content storage that configuration versions point into, not a second history to browse.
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
  /** True until the listing lands: "nothing uploaded yet" is only true once it has. */
  protected readonly loading = signal(true);
  /** Client-side refusal (too large, wrong type) or a failed upload. */
  protected readonly uploadError = signal('');

  protected readonly serviceId = computed(() => this.formModel?.serviceId() ?? '');

  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.option().attribute),
  );

  protected readonly id = `app-artifact-${nextId++}`;

  /** Loaded once per service, to resolve the selected id to a file name and size. */
  ngOnInit(): void {
    this.load();
  }

  protected readonly label = computed(() => optionTitle(this.option()));

  /**
   * The stored file the control currently points at - what the service runs once the form is
   * saved. Read from the control rather than from the newest generation, so an upload that has
   * not been saved yet shows as the pending choice and a saved older selection shows as itself.
   * A method, not a computed: a FormControl's value is not a signal.
   */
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
          // the new generation becomes the selection, but only saving the form applies it -
          // that save is what writes the service version naming this file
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
    // without case: a build tool that writes `app.JAR` still made a jar
    const accept = this.option().accept;
    const name = file.name.toLowerCase();
    if (accept && !accept.split(',').some((suffix) => name.endsWith(suffix.trim().toLowerCase()))) {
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
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    this.artifacts.listServiceArtifacts(this.serviceId(), this.option().artifactType).subscribe({
      next: (artifacts) => {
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
