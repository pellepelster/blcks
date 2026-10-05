import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import {
  ArtifactConfigurationOption,
  ArtifactResponse,
  ArtifactsControllerService,
  ChoiceConfigurationOption,
  ConfigurationOption,
  ListConfigurationOption,
  ServiceFrontendConfiguration,
  ServiceLinkGroupResponse,
  ServiceResponse,
  ServicesControllerService,
} from '../../api';
import { EditableService, resolveService, ServiceLoader } from '../editable-service';
import {
  displayTitle,
  editorSections,
  localizeConfiguration,
  listItemSummary,
  optionTitle,
  sectionOptionValues,
} from '../../dynamic-form';
import { OPTION_TYPE } from '../../dynamic-form/wizard-form';
import { Translations } from '../../i18n';
import { RequestState, WHOLE_LIST_PAGE_SIZE } from '../../shared';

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

@Component({
  selector: 'blcks-service-view',
  imports: [RequestState],
  templateUrl: './service-view.html',
  styleUrl: './service-view.css',
})
export class ServiceView {
  protected readonly t = inject(Translations).messages;

  private readonly serviceService = inject(ServicesControllerService);
  private readonly artifacts = inject(ArtifactsControllerService);
  private readonly route = inject(ActivatedRoute);
  private readonly id = this.route.snapshot.paramMap.get('id')!;

  readonly expectedType = input<string | undefined>(undefined);

  readonly load = input.required<ServiceLoader>();

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  protected readonly loadError = signal(false);

  protected readonly artifactsError = signal(false);

  protected readonly linksError = signal(false);

  protected readonly failed = computed(() => this.loadError() || this.notFound());

  protected readonly failureText = computed(() =>
    this.loadError() ? this.t().services.view.errorText : this.t().services.view.notFound,
  );

  private readonly loaded = signal<ServiceFrontendConfiguration | null>(null);
  private readonly selected = computed(() => {
    const config = this.loaded();
    return config && localizeConfiguration(this.t().services.configuration, config);
  });
  private readonly service = signal<EditableService | null>(null);

  private readonly generations = signal<Record<string, ArtifactResponse[]>>({});
  private readonly requested = new Set<string>();

  private readonly services = signal<ServiceResponse[] | null>(null);
  private readonly linkGroups = signal<Record<string, ServiceLinkGroupResponse[]>>({});
  private readonly linkGroupsRequested = new Set<string>();
  private servicesRequested = false;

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
        entries: sectionOptionValues(section, service).flatMap(({ option, value }) => {
          if (option.type === OPTION_TYPE.artifact) {
            return this.artifactEntries(option as ArtifactConfigurationOption, value);
          }
          if (option.type === OPTION_TYPE.serviceLink) {
            return this.linkEntries(option, value);
          }
          return [{ label: optionTitle(option), value: this.format(option.type, option, value) }];
        }),
      };
    });
  });

  constructor() {
    effect((onCleanup) => {
      const loader = this.load();
      const expectedType = this.expectedType();
      this.loading.set(true);
      this.notFound.set(false);
      this.loadError.set(false);

      const subscription = resolveService(
        loader,
        this.id,
        this.serviceService,
        expectedType,
      ).subscribe((resolved) => {
        if (resolved.kind !== 'found') {
          (resolved.kind === 'error' ? this.loadError : this.notFound).set(true);
          this.loading.set(false);
          return;
        }

        this.loaded.set(resolved.config);
        this.service.set(resolved.service);
        this.loading.set(false);
      });
      onCleanup(() => subscription.unsubscribe());
    });

    effect(() => {
      const config = this.selected();
      if (!config) {
        return;
      }
      for (const type of this.artifactTypes(config)) {
        if (this.requested.has(type)) {
          continue;
        }
        this.requested.add(type);
        this.artifacts.listServiceArtifacts(this.id, type, 0, WHOLE_LIST_PAGE_SIZE).subscribe({
          next: ({ items: artifacts }) =>
            this.generations.update((all) => ({ ...all, [type]: artifacts })),
          error: () => {
            this.artifactsError.set(true);
            this.generations.update((all) => ({ ...all, [type]: [] }));
          },
        });
      }
    });

    effect(() => {
      const config = this.selected();
      const service = this.service();
      if (!config || !service) {
        return;
      }
      const links = this.links(config, service);
      if (links.length === 0) {
        return;
      }
      if (!this.servicesRequested) {
        this.servicesRequested = true;
        this.serviceService.listServices(0, WHOLE_LIST_PAGE_SIZE).subscribe({
          next: ({ items: services }) => this.services.set(services),
          error: () => {
            this.linksError.set(true);
            this.services.set([]);
          },
        });
      }
      for (const link of links) {
        if (this.linkGroupsRequested.has(link.service)) {
          continue;
        }
        this.linkGroupsRequested.add(link.service);
        this.serviceService.listServiceLinkVariables(link.service).subscribe({
          next: (groups) => this.linkGroups.update((all) => ({ ...all, [link.service]: groups })),
          error: () => {
            this.linksError.set(true);
            this.linkGroups.update((all) => ({ ...all, [link.service]: [] }));
          },
        });
      }
    });
  }

  private links(
    config: ServiceFrontendConfiguration,
    service: EditableService,
  ): { service: string; groups: string[] }[] {
    return editorSections(config.editor)
      .flatMap((section) => sectionOptionValues(section, service))
      .filter(({ option }) => option.type === OPTION_TYPE.serviceLink)
      .flatMap(({ value }) => (Array.isArray(value) ? value : []))
      .filter((link) => typeof link?.service === 'string')
      .map((link) => ({
        service: link.service as string,
        groups: Array.isArray(link.groups) ? (link.groups as string[]) : [],
      }));
  }

  private linkEntries(option: ConfigurationOption, value: unknown): ViewEntry[] {
    const links = Array.isArray(value) ? (value as { service: string; groups: string[] }[]) : [];
    if (links.length === 0) {
      return [{ label: optionTitle(option), value: '-' }];
    }
    return links.map((link) => {
      const name =
        this.services()?.find((service) => service.id === link.service)?.name ??
        this.t().services.view.link.unknownService;
      const variables = (this.linkGroups()[link.service] ?? [])
        .filter((group) => (link.groups ?? []).includes(group.id))
        .flatMap((group) => group.variables.map((variable) => variable.name));
      return {
        label: `${optionTitle(option)}: ${name}`,
        value: variables.length > 0 ? variables.join(', ') : '-',
      };
    });
  }

  private artifactTypes(config: ServiceFrontendConfiguration): string[] {
    const types = editorSections(config.editor)
      .flatMap((section) => sectionOptionValues(section, null))
      .map(({ option }) => option)
      .filter((option: ConfigurationOption) => option.type === OPTION_TYPE.artifact)
      .map((option) => (option as ArtifactConfigurationOption).artifactType);
    return [...new Set(types)];
  }

  private artifactEntries(option: ArtifactConfigurationOption, value: unknown): ViewEntry[] {
    const selected = typeof value === 'string' ? value : '';
    const artifact = selected
      ? this.generations()[option.artifactType]?.find((candidate) => candidate.id === selected)
      : undefined;

    return [
      { label: optionTitle(option), value: artifact?.filename ?? '-' },
      { label: this.t().services.view.artifact.sha256, value: artifact?.sha256 ?? '-' },
    ];
  }

  private format(type: string, option: unknown, value: unknown): string {
    if (
      value === undefined ||
      value === null ||
      value === '' ||
      (Array.isArray(value) && value.length === 0)
    ) {
      return '-';
    }
    if (type === OPTION_TYPE.boolean) {
      return value ? this.t().common.yes : this.t().common.no;
    }
    if (type === OPTION_TYPE.list) {
      const listOption = option as ListConfigurationOption;
      return (value as Record<string, unknown>[])
        .map((item) => {
          const label = listItemSummary(listOption, item);
          const nested = (listOption.lists ?? [])
            .map((sub) => {
              const entries = (item[sub.attribute] as Record<string, unknown>[] | undefined) ?? [];
              return entries.map((entry) => listItemSummary(sub, entry)).join(', ');
            })
            .filter((rendered) => rendered.length > 0);
          return nested.length > 0 ? `${label} (${nested.join('; ')})` : label;
        })
        .join(', ');
    }
    if (type === OPTION_TYPE.choice) {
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
