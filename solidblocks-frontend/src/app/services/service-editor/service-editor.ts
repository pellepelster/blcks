import {
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';

import {
  ErrorMessageResponse,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { EditableService, ServiceLoader, ServiceSaver } from '../editable-service';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';
import {
  buildForm,
  ConfigContainer,
  DynamicFormModel,
  editorSections,
  formToJson,
  populateForm,
} from '../../dynamic-form';

/**
 * Generic, config-driven service editor. It loads the service together with the
 * matching {@link ServiceFrontendConfiguration}, builds a reactive form from the type's
 * `editor` definition (one stacked section per `editor.sections` container) and
 * pre-fills it from the service's stored configuration. Container and option
 * rendering is shared with the create wizard (see {@link ConfigContainer}).
 *
 * Designed to be hosted by type-specific editors (e.g. the pages `PageEditor`):
 * scope it with [expectedType], listen to (serviceLoaded) for the loaded service,
 * and project custom components into the `[before-form]` / `[after-form]` slots.
 */
@Component({
  selector: 'app-service-editor',
  imports: [ConfigContainer, RouterLink, FormErrors, PageHeader],
  templateUrl: './service-editor.html',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceEditor }],
})
export class ServiceEditor implements DynamicFormModel, OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly route = inject(ActivatedRoute);
  private readonly id = this.route.snapshot.paramMap.get('id')!;

  /**
   * Service type this editor is scoped to (e.g. `pages`); services of any other
   * type render as not found. Falls back to the route's `serviceType` data when
   * the editor is routed directly instead of hosted by a type-specific editor.
   */
  readonly expectedType = input<string | undefined>(undefined);

  /**
   * Where the service is read from and written to; both default to the generic
   * /services endpoint. Type-specific hosts (e.g. the pages editor) supply their
   * own endpoints, whose responses carry the type's custom attributes.
   */
  readonly load = input<ServiceLoader | undefined>(undefined);
  readonly save = input<ServiceSaver | undefined>(undefined);

  /** Emits the service once it is loaded, for the hosting editor's custom components. */
  readonly serviceLoaded = output<EditableService>();

  /** Full configuration json assembled so far, exposed to custom controls via {@link DynamicFormModel}. */
  readonly model = signal<Record<string, unknown>>({});
  /** The configured service's type, exposed to custom controls via {@link DynamicFormModel}. */
  readonly serviceType = computed(() => this.selected()?.type ?? '');

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly selected = signal<ServiceFrontendConfiguration | null>(null);
  /** The service's (immutable) name, shown in the header since it is not editable. */
  protected readonly serviceName = signal('');

  private readonly form = signal<FormGroup | null>(null);

  protected readonly editor = computed(() => this.selected()?.editor ?? null);
  protected readonly sections = computed(() => this.editor()?.sections ?? []);

  protected sectionGroup(id: string): FormGroup {
    return this.form()?.get(id) as FormGroup;
  }

  ngOnInit(): void {
    const load = this.load() ?? ((id: string) => this.serviceService.get(id));
    forkJoin({
      service: load(this.id),
      configs: this.serviceService.uiConfigurations(),
    }).subscribe({
      next: ({ service, configs }) => {
        const config = configs.find((candidate) => candidate.type === service.type);
        const expectedType = this.expectedType() ?? this.route.snapshot.data['serviceType'];
        const typeMismatch = expectedType !== undefined && service.type !== expectedType;
        if (!config || typeMismatch) {
          this.notFound.set(true);
          this.loading.set(false);
          return;
        }

        this.selected.set(config);
        this.serviceName.set(service.name);
        this.serviceLoaded.emit(service);
        const sections = editorSections(config.editor);
        const form = buildForm(this.fb, sections);
        populateForm(this.fb, sections, form, service);
        this.form.set(form);
        this.loading.set(false);

        const update = () => this.model.set(formToJson(sections, form));
        update();
        form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(update);
      },
      error: () => {
        this.notFound.set(true);
        this.loading.set(false);
      },
    });
  }

  /** The whole form has validation errors — guards the save. */
  protected formInvalid(): boolean {
    const form = this.form();
    return !!form && form.invalid;
  }

  protected submit(): void {
    const editor = this.editor();
    const form = this.form();
    if (!editor || !form) {
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const configuration = formToJson(editorSections(editor), form);
    const save =
      this.save() ??
      ((id: string, body: Record<string, unknown>) => this.serviceService.update(id, body));

    save(this.id, { ...configuration }).subscribe({
      next: () => this.router.navigate(['/home']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, 'Could not update service.'));
        this.submitting.set(false);
      },
    });
  }
}
