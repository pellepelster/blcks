import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import {
  ErrorMessageResponse,
  ServiceLinkConfigurationOption,
  ServiceLinkGroupResponse,
  ServiceResponse,
  ServicesControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { Modal, serviceTypeLabel, ServiceTypeLabelPipe, WHOLE_LIST_PAGE_SIZE } from '../../shared';
import { DynamicFormModel } from '../dynamic-form-model';
import { FieldShell } from '../field-shell/field-shell';
import { optionTitle } from '../wizard-form';

export interface ServiceLinkValue {
  service: string;
  groups: string[];
}

@Component({
  selector: 'blcks-service-link-select',
  imports: [ReactiveFormsModule, FieldShell, Modal, ServiceTypeLabelPipe],
  templateUrl: './service-link-select.html',
})
export class ServiceLinkSelect implements OnInit {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly services = inject(ServicesControllerService);
  private readonly formModel = inject(DynamicFormModel, { optional: true });

  readonly option = input.required<ServiceLinkConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly all = signal<ServiceResponse[]>([]);
  protected readonly loadFailed = signal(false);
  protected readonly loading = signal(true);

  protected readonly offered = signal<Record<string, ServiceLinkGroupResponse[]>>({});
  protected readonly groupsFailed = signal<Record<string, boolean>>({});

  protected readonly draft = signal<{ service: string; groups: string[] } | null>(null);

  private readonly linkAttempted = signal(false);

  protected readonly linkMissing = computed(() => {
    const draft = this.draft();
    return this.linkAttempted() && !!draft && (!draft.service || draft.groups.length === 0);
  });

  private readonly revision = signal(0);

  protected readonly serviceId = computed(() => this.formModel?.serviceId() ?? '');

  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field.startsWith(this.option().attribute)),
  );

  protected readonly noCandidatesText = computed(() => {
    if (this.loading() || this.loadFailed() || this.candidates().length > 0) {
      return null;
    }
    const linkable = this.all().some(
      (service) =>
        this.option().targetTypes.includes(service.type) && service.id !== this.serviceId(),
    );
    const texts = this.t().dynamicForm.serviceLink;
    if (linkable) {
      return texts.allLinked;
    }
    const types = this.option()
      .targetTypes.map((type) => serviceTypeLabel(this.t(), type))
      .join(' / ');
    return this.translations.format(texts.noneToLink, { types });
  });

  protected readonly candidates = computed(() => {
    const linked = new Set(this.links().map((link) => link.service));
    return this.all().filter(
      (service) =>
        this.option().targetTypes.includes(service.type) &&
        service.id !== this.serviceId() &&
        !linked.has(service.id),
    );
  });

  protected readonly id = `app-service-link-${nextId++}`;

  ngOnInit(): void {
    if (!this.serviceId()) {
      this.loading.set(false);
      return;
    }
    this.services.listServices(0, WHOLE_LIST_PAGE_SIZE).subscribe({
      next: ({ items: services }) => {
        this.all.set(services);
        this.loading.set(false);
        this.links().forEach((link) => this.loadGroups(link.service));
      },
      error: () => {
        this.loadFailed.set(true);
        this.loading.set(false);
      },
    });
  }

  protected readonly label = computed(() => optionTitle(this.option()));

  protected readonly links = computed<ServiceLinkValue[]>(() => {
    this.revision();
    const value = this.control().value;
    return Array.isArray(value) ? (value as ServiceLinkValue[]) : [];
  });

  protected serviceName(id: string): string {
    return (
      this.all().find((service) => service.id === id)?.name ??
      this.t().services.view.link.unknownService
    );
  }

  protected tickedGroups(link: ServiceLinkValue): ServiceLinkGroupResponse[] {
    return (this.offered()[link.service] ?? []).filter((group) => link.groups.includes(group.id));
  }

  protected remove(index: number): void {
    this.write(this.links().filter((_, at) => at !== index));
  }

  protected openDialog(): void {
    this.linkAttempted.set(false);
    this.draft.set({ service: '', groups: [] });
  }

  protected cancel(): void {
    this.linkAttempted.set(false);
    this.draft.set(null);
  }

  protected pick(event: Event): void {
    const service = (event.target as HTMLSelectElement).value;
    this.draft.set({ service, groups: [] });
    if (service) {
      this.loadGroups(service);
    }
  }

  protected toggleGroup(id: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    this.draft.update((draft) => {
      if (!draft) {
        return draft;
      }
      const groups = checked ? [...draft.groups, id] : draft.groups.filter((group) => group !== id);
      return { ...draft, groups };
    });
  }

  protected confirm(): void {
    const draft = this.draft();
    if (!draft) {
      return;
    }
    if (!draft.service || draft.groups.length === 0) {
      this.linkAttempted.set(true);
      return;
    }
    const order = (this.offered()[draft.service] ?? []).map((group) => group.id);
    const groups = order.filter((id) => draft.groups.includes(id));
    this.write([...this.links(), { service: draft.service, groups }]);
    this.linkAttempted.set(false);
    this.draft.set(null);
  }

  private write(links: ServiceLinkValue[]): void {
    this.control().setValue(links);
    this.control().markAsDirty();
    this.revision.update((value) => value + 1);
  }

  private loadGroups(service: string): void {
    if (this.offered()[service]) {
      return;
    }
    this.services.listServiceLinkVariables(service).subscribe({
      next: (groups) => this.offered.update((all) => ({ ...all, [service]: groups })),
      error: () => this.groupsFailed.update((all) => ({ ...all, [service]: true })),
    });
  }
}

let nextId = 0;
