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

import {
  ErrorMessageResponse,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { EditableService, resolveService, ServiceLoader, ServiceSaver } from '../editable-service';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { Translations } from '../../i18n';
import { PageHeader } from '../../page-header/page-header';
import {
  buildForm,
  ConfigContainer,
  DynamicFormModel,
  editorSections,
  localizeConfiguration,
  formToJson,
  populateForm,
} from '../../dynamic-form';
import { ALERT_ONLY_OPTION_TYPES } from '../../dynamic-form/wizard-form';
import { RequestState, ServiceTypeLabelPipe, usePageTitle } from '../../shared';

/**
 * A config-driven service editor. It loads the service with its
 * {@link ServiceFrontendConfiguration}, builds a reactive form from the type's `editor` definition,
 * one stacked section per `editor.sections` container, and pre-fills it from the stored
 * configuration. Container and option rendering is shared with the create wizard (see
 * {@link ConfigContainer}).
 *
 * Hosted by a type-specific editor, which scopes it with [expectedType] and hands it the [load]
 * and [save] its type needs.
 */
@Component({
  selector: 'blcks-service-editor',
  imports: [
    ConfigContainer,
    RouterLink,
    FormErrors,
    PageHeader,
    RequestState,
    ServiceTypeLabelPipe,
  ],
  templateUrl: './service-editor.html',
  providers: [{ provide: DynamicFormModel, useExisting: ServiceEditor }],
})
export class ServiceEditor implements DynamicFormModel, OnInit {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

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
   * Where the service is read from and written to. There is no generic single
   * service endpoint - every type-specific host (e.g. the pages editor) supplies
   * its own endpoints, whose responses carry the type's custom attributes.
   */
  readonly load = input.required<ServiceLoader>();
  readonly save = input.required<ServiceSaver>();

  /**
   * The configuration json assembled so far, given to custom controls through
   * {@link DynamicFormModel}. Assembled when it is read rather than on every keystroke, because
   * only a custom control asks for it. {@link formRevision} makes it recompute, because a
   * FormGroup's value is not a signal.
   */
  readonly model = computed<Record<string, unknown>>(() => {
    this.formRevision();
    const form = this.form();
    const editor = this.editor();
    return form && editor ? formToJson(editorSections(editor), form) : {};
  });

  /** Bumped on every form change, so {@link model} is stale to no reader. */
  private readonly formRevision = signal(0);
  /** The configured service's type, exposed to custom controls via {@link DynamicFormModel}. */
  readonly serviceType = computed(() => this.selected()?.type ?? '');
  /** The edited service's id, for controls that address the service itself (e.g. uploads). */
  readonly serviceId = computed(() => this.id);

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  /** The service or the configurations could not be read; not the same as a service that is not there. */
  protected readonly loadError = signal(false);

  /** Either read failure, as {@link RequestState} takes it; both replace the editor with an alert. */
  protected readonly failed = computed(() => this.loadError() || this.notFound());

  /** Which of the two failures happened; the reader is told them apart. */
  protected readonly failureText = computed(() =>
    this.loadError() ? this.t().services.view.errorText : this.t().services.view.notFound,
  );

  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  private readonly loaded = signal<ServiceFrontendConfiguration | null>(null);
  /** The type's configuration in the active locale (see {@link localizeConfiguration}). */
  protected readonly selected = computed(() => {
    const config = this.loaded();
    return config && localizeConfiguration(this.t().services.configuration, config);
  });
  /** The service's (immutable) name, shown in the header since it is not editable. */
  protected readonly serviceName = signal('');

  private readonly form = signal<FormGroup | null>(null);

  protected readonly editor = computed(() => this.selected()?.editor ?? null);
  protected readonly sections = computed(() => this.editor()?.sections ?? []);

  /**
   * The fields the form renders a control for. A backend error naming anything else - a field
   * inside a list item, a list as a whole, or a key-value editor whose inputs are named by row -
   * has no control to appear under, and the alert shows it instead of it being lost.
   */
  protected readonly inlineFields = computed(() =>
    editorSections(this.editor() ?? { title: '', sections: [] })
      .flatMap((section) => section.containers)
      .flatMap((container) => container.options)
      .filter((option) => !ALERT_ONLY_OPTION_TYPES.has(option.type))
      .map((option) => option.attribute),
  );

  protected sectionGroup(id: string): FormGroup {
    return this.form()?.get(id) as FormGroup;
  }

  ngOnInit(): void {
    const expectedType = this.expectedType();
    resolveService(this.load(), this.id, this.serviceService, expectedType).subscribe(
      (resolved) => {
        if (resolved.kind !== 'found') {
          (resolved.kind === 'error' ? this.loadError : this.notFound).set(true);
          this.loading.set(false);
          return;
        }

        const { service, config } = resolved;
        this.loaded.set(config);
        this.serviceName.set(service.name);
        const sections = editorSections(config.editor);
        const form = buildForm(this.fb, sections);
        populateForm(this.fb, sections, form, service);
        this.form.set(form);
        this.loading.set(false);

        form.valueChanges
          .pipe(takeUntilDestroyed(this.destroyRef))
          .subscribe(() => this.formRevision.update((revision) => revision + 1));
      },
    );
  }

  /**
   * The service this editor is about, and where saving or cancelling returns to. The type comes
   * from the host or from the route it was reached through, and is what the view is addressed by.
   */
  protected readonly serviceRoute = computed(() => {
    // the loaded service names its own type; before it lands, the host or the route says which
    const type =
      this.serviceType() || this.expectedType() || this.route.snapshot.data['serviceType'];
    return type ? ['/services', type, this.id] : ['/home'];
  });

  protected submit(): void {
    const editor = this.editor();
    const form = this.form();
    if (!editor || !form || this.submitting()) {
      return;
    }
    // A form that does not pass says so on its fields rather than greying Save: touched, every
    // control shows its own message (FRONTEND.md, "a step says what is missing").
    if (form.invalid) {
      form.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errors.set([]);

    const configuration = formToJson(editorSections(editor), form);

    this.save()(this.id, { ...configuration }).subscribe({
      // back to the service that was edited, so the reader sees what they changed rather than a
      // list they have to find it in again; see FRONTEND.md, "Editing returns to what was edited"
      next: () => this.router.navigate(this.serviceRoute()),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, this.t().services.editor.failed));
        this.submitting.set(false);
      },
    });
  }

  constructor() {
    usePageTitle(() =>
      this.serviceName()
        ? this.translations.format(this.t().services.editor.pageTitle, { name: this.serviceName() })
        : '',
    );
  }
}
