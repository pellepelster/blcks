import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, FormGroup } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';

import { ErrorMessageResponse, ServiceConfiguration, ServiceControllerService } from '../../api';
import { FormErrors, toErrorMessages } from '../../form-errors/form-errors';
import { PageHeader } from '../../page-header/page-header';
import { ConfigContainer } from '../service-wizard/config-container/config-container';
import {
  buildForm,
  editorSections,
  extractServiceName,
  formToJson,
  populateForm,
} from '../service-wizard/wizard-form';

/**
 * Generic, config-driven service editor. It loads the service together with the
 * matching {@link ServiceConfiguration}, builds a reactive form from the type's
 * `editor` definition (one tab per `editor.tabs` entry) and pre-fills it from the
 * service's stored configuration. Container and option rendering is shared with
 * the create wizard (see {@link ConfigContainer}).
 */
@Component({
  selector: 'app-service-editor',
  imports: [ConfigContainer, RouterLink, FormErrors, PageHeader],
  templateUrl: './service-editor.html',
  styleUrl: './service-editor.css',
})
export class ServiceEditor {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServiceControllerService);
  private readonly router = inject(Router);
  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id')!;

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly submitting = signal(false);
  protected readonly errors = signal<ErrorMessageResponse[]>([]);

  protected readonly selected = signal<ServiceConfiguration | null>(null);
  protected readonly tabIndex = signal(0);

  private readonly form = signal<FormGroup | null>(null);

  protected readonly editor = computed(() => this.selected()?.editor ?? null);
  protected readonly tabs = computed(() => this.editor()?.tabs ?? []);
  protected readonly currentTab = computed(() => this.tabs()[this.tabIndex()] ?? null);
  protected readonly tabGroup = computed(
    () => this.form()?.get(this.currentTab()?.id ?? '') as FormGroup,
  );

  constructor() {
    forkJoin({
      service: this.serviceService.get(this.id),
      configs: this.serviceService.uiConfigurations(),
    }).subscribe({
      next: ({ service, configs }) => {
        const config = configs.find((candidate) => candidate.type === service.type);
        if (!config) {
          this.notFound.set(true);
          this.loading.set(false);
          return;
        }

        this.selected.set(config);
        const sections = editorSections(config.editor);
        const form = buildForm(this.fb, sections);
        populateForm(this.fb, sections, form, service.configuration);
        this.form.set(form);
        this.loading.set(false);
      },
      error: () => {
        this.notFound.set(true);
        this.loading.set(false);
      },
    });
  }

  protected goTo(index: number): void {
    this.tabIndex.set(index);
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
    const name = extractServiceName(configuration);
    if (!name) {
      this.errors.set([
        { code: 'name_required', field: '', message: 'A service name is required.' },
      ]);
      this.submitting.set(false);
      return;
    }

    this.serviceService.update(this.id, { name, configuration }).subscribe({
      next: () => this.router.navigate(['/services']),
      error: (error: HttpErrorResponse) => {
        this.errors.set(toErrorMessages(error, 'Could not update service.'));
        this.submitting.set(false);
      },
    });
  }
}
