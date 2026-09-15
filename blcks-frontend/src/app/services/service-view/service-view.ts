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

/**
 * Read-only counterpart of the service editor: renders the type's `editor`
 * sections as plain label/value rows instead of (disabled) input controls.
 * Deliberately chrome-free - the hosting shell (e.g. the pages view) owns the
 * page header, summary and navigation.
 */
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

  protected readonly loading = signal(true);
  protected readonly notFound = signal(false);
  /** The service or the configurations could not be read; not the same as a service that is not there. */
  protected readonly loadError = signal(false);

  /**
   * The generations listing failed. Its own signal rather than {@link loadError}: the configuration
   * is read and on screen, and only the file name and checksum behind an artifact option are
   * missing. Both of those render `-`, which is what an option carrying no value reads as, so the
   * failure is said above the sections instead of being left to look like an empty field.
   */
  protected readonly artifactsError = signal(false);

  /**
   * The services listing or a link's variables failed. Without either, a link row names its target
   * `unknownService` and hands over no variables - both of which read as a link that says nothing
   * rather than as a read that did not answer.
   */
  protected readonly linksError = signal(false);

  /** Either read failure, as {@link RequestState} takes it; both replace the view with an alert. */
  protected readonly failed = computed(() => this.loadError() || this.notFound());

  /** Which of the two failures happened; the reader is told them apart. */
  protected readonly failureText = computed(() =>
    this.loadError() ? this.t().services.view.errorText : this.t().services.view.notFound,
  );

  private readonly loaded = signal<ServiceFrontendConfiguration | null>(null);
  /** The type's configuration in the active locale (see {@link localizeConfiguration}). */
  private readonly selected = computed(() => {
    const config = this.loaded();
    return config && localizeConfiguration(this.t().services.configuration, config);
  });
  private readonly service = signal<EditableService | null>(null);

  /**
   * The stored generations of each artifact type the type's editor declares, keyed by
   * `artifactType`. An artifact's configuration value is the id of the generation the
   * service runs, which says nothing to a reader - these are what turns it back into a
   * filename and a checksum.
   */
  private readonly generations = signal<Record<string, ArtifactResponse[]>>({});
  /** The artifact types already asked for, so a second look does not ask again. */
  private readonly requested = new Set<string>();

  /**
   * What a link's rows are rendered from: the tenant's services, to show a target by name, and
   * the groups each linked service offers, to show the variables the ticked ones contribute.
   */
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
    // Keyed on the loader rather than run once: a host that views one service at several
    // configuration versions swaps the loader instead of the route, and Angular reuses the
    // component across such a navigation.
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

    // The generations belong to the service, not to a configuration version: every version
    // a generation was saved with keeps it alive, so one listing serves them all, however
    // many versions this view is pointed at. `requested` is what keeps it to one - the
    // signal is only written when a response lands, and reading it here would re-run this.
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
        // The newest generations, which is what a rollout picks from; the older ones are the
        // artifact history and are not shown here.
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

    // A link names a service by id and a group by its id; both read as nothing to a reader,
    // so the services are listed once and each linked one is asked what it offers.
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
        // A lookup that turns a link's service id into a name, so it reads the whole list rather
        // than a window of it.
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

  /** Every link the service's servicelink options hold. */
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

  /**
   * A link renders as one row per linked service: the target's name, then the variables its
   * ticked groups hand over - the names the application sees, which is what a reader checking
   * a deployment wants to compare against. Reads `-` while nothing is linked.
   */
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

  /** The artifact types the type's editor declares, each listed once. */
  private artifactTypes(config: ServiceFrontendConfiguration): string[] {
    const types = editorSections(config.editor)
      .flatMap((section) => sectionOptionValues(section, null))
      .map(({ option }) => option)
      .filter((option: ConfigurationOption) => option.type === OPTION_TYPE.artifact)
      .map((option) => (option as ArtifactConfigurationOption).artifactType);
    return [...new Set(types)];
  }

  /**
   * An artifact renders as the two things that identify what the service ran: the file name it was
   * uploaded as, and the checksum of its bytes, because a name is reused across builds and a digest
   * is not. Both read `-` until the generations are listed, and when no id matches.
   *
   * Not the generation number, which counts uploads and invites confusion with the configuration
   * version.
   */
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
    if (type === OPTION_TYPE.boolean) {
      return value ? this.t().common.yes : this.t().common.no;
    }
    if (type === OPTION_TYPE.list) {
      // the same summary the editor labels an item card with, so a database reads the same
      // way in both places instead of as its raw attributes
      const listOption = option as ListConfigurationOption;
      return (value as Record<string, unknown>[])
        .map((item) => {
          const label = listItemSummary(listOption, item);
          // an item's own lists are not part of its label, so they are spelled out after it -
          // the nesting the editor shows, in a tab that has only text to show it with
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
