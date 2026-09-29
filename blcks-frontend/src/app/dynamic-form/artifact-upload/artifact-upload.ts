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

/**
 * Control for an `artifact` option: the file the edited service runs.
 *
 * Picking a file uploads it at once, as its own act stored as a new generation beside the previous
 * ones, while the bound control holds the id of the generation the service should use. Saving the
 * form is what switches over, by writing a configuration version that names the new file.
 *
 * There is no generation picker. The artifact is one value inside the versioned configuration, so a
 * service version already says which file it runs; rolling back means deploying an earlier version.
 * Generations exist underneath as content storage a configuration version points into, not as a
 * second history to browse.
 *
 * It needs the service to exist, so it is rendered in an editor alone; without a service id it says
 * so rather than offering an upload with nowhere to go.
 */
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
  /** True until the listing lands: "nothing uploaded yet" is only true once it has. */
  protected readonly loading = signal(true);
  /**
   * Why the upload did not happen: the client-side refusal (too large, wrong type), or what the
   * backend answered when it refused one it was sent. Carried as messages rather than as one
   * string so a refused upload says the backend's own words.
   */
  protected readonly uploadErrors = signal<ErrorMessageResponse[]>([]);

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
          // the new generation becomes the selection, but only saving the form applies it -
          // that save is what writes the service version naming this file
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

  /** Why the file cannot be uploaded, or an empty string when it can. */
  private refuse(file: File): string {
    const max = this.option().maxSizeBytes;
    if (max !== undefined && file.size > max) {
      return this.translations.format(this.t().dynamicForm.artifact.tooLarge, {
        size: formatBytes(max),
      });
    }
    // without case: a build tool that writes `app.JAR` still made a jar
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

  /** The shared formatter: a jar's size reads the way every other size in the console does. */
  protected size(artifact: ArtifactResponse): string {
    return formatBytes(artifact.sizeBytes);
  }

  private load(): void {
    if (!this.serviceId()) {
      this.loading.set(false);
      return;
    }
    this.loading.set(true);
    // The newest generations alone: the picker offers what a rollout would use, and an older
    // generation is reached from the service's own artifact history.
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
