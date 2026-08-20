import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  ChoiceConfigurationOption,
  ServiceFrontendConfiguration,
  ServicesControllerService,
} from '../../api';
import { EditableService, resolveService, ServiceLoader } from '../editable-service';
import { displayTitle, editorSections, optionTitle, sectionOptionValues } from '../../dynamic-form';
import { OPTION_TYPE } from '../../dynamic-form/wizard-form';
import { Translations } from '../../i18n';

interface ViewEntry {
  label: string;
  value: string;
}

interface ViewSection {
  id: string;
  title: string;
  description?: string;
  entries: ViewEntry[];
}

/**
 * Read-only counterpart of the service editor: renders the type's `editor`
 * sections as plain label/value rows instead of (disabled) input controls.
 * Deliberately chrome-free - the hosting shell (e.g. the pages view) owns the
 * page header, summary and navigation.
 */
@Component({
  selector: 'blcks-service-view',
  templateUrl: './service-view.html',
  styleUrl: './service-view.css',
})
export class ServiceView implements OnInit {
  protected readonly t = inject(Translations).messages;

  private readonly serviceService = inject(ServicesControllerService);
  private readonly route = inject(ActivatedRoute);
  private readonly id = this.route.snapshot.paramMap.get('id')!;

  /**
   * Service type this view is scoped to; other types render as not found.
   * Falls back to the route's `serviceType` data when the view is routed
   * directly (e.g. as a tab child) instead of hosted by a type-specific view.
   */
  readonly expectedType = input<string | undefined>(undefined);

  /**
   * Where the service is read from. There is no generic single service endpoint -
   * every type-specific host supplies its own (e.g. the pages view).
   */
  readonly load = input.required<ServiceLoader>();

  /** Emits the service once it is loaded, for the hosting view's custom components. */
  readonly serviceLoaded = output<EditableService>();

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);

  private readonly selected = signal<ServiceFrontendConfiguration | null>(null);
  private readonly service = signal<EditableService | null>(null);

  protected readonly sections = computed<ViewSection[]>(() => {
    const config = this.selected();
    const service = this.service();
    if (!config || !service) {
      return [];
    }

    return editorSections(config.editor).map((section) => {
      const container = section.containers[0];
      return {
        id: section.id,
        title: displayTitle(container),
        description: container.description,
        // An artifact's stored value is the id of the generation the service runs, which
        // says nothing to a reader; the file itself lives in the editor, where the control
        // lists the generations by name and version. Showing the raw id here would be worse
        // than leaving it out until this view can list them too.
        entries: sectionOptionValues(section, service)
          .filter(({ option }) => option.type !== OPTION_TYPE.artifact)
          .map(({ option, value }) => ({
            label: optionTitle(option),
            value: this.format(option.type, option, value),
          })),
      };
    });
  });

  ngOnInit(): void {
    const expectedType = this.expectedType() ?? this.route.snapshot.data['serviceType'];
    resolveService(this.load(), this.id, this.serviceService, expectedType).subscribe(
      (resolved) => {
        if (!resolved) {
          this.notFound.set(true);
          this.loading.set(false);
          return;
        }

        this.selected.set(resolved.config);
        this.service.set(resolved.service);
        this.serviceLoaded.emit(resolved.service);
        this.loading.set(false);
      },
    );
  }

  /** Human readable rendering of a stored option value. */
  private format(type: string, option: unknown, value: unknown): string {
    if (
      value === undefined ||
      value === null ||
      value === '' ||
      (Array.isArray(value) && value.length === 0)
    ) {
      return '-';
    }
    if (type === 'secret') {
      return '••••••••';
    }
    if (type === 'boolean') {
      return value ? 'yes' : 'no';
    }
    if (type === 'choice') {
      const choices = (option as ChoiceConfigurationOption).choices ?? [];
      const labelOf = (name: unknown) =>
        choices.find((choice) => choice.name === name)?.label ?? String(name);
      return Array.isArray(value) ? value.map(labelOf).join(', ') : labelOf(value);
    }
    if (Array.isArray(value)) {
      return value.map((item) => this.format('', undefined, item)).join(', ');
    }
    if (typeof value === 'object') {
      return Object.entries(value as Record<string, unknown>)
        .map(([key, entry]) => `${key}=${entry}`)
        .join(', ');
    }
    return String(value);
  }
}
