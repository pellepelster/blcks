import { Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  FormArray,
  FormBuilder,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
} from '@angular/forms';

import {
  ConfigurationOption,
  ErrorMessageResponse,
  LinkableServiceResponse,
  LinkVariableResponse,
  ServiceLinkRequest,
  ServicesControllerService,
} from '../../api';
import { Input, optionTitle } from '../../dynamic-form';

/** Display metadata for a linked service, resolved from the candidate list or a stored link. */
interface LinkMeta {
  name: string;
  type: string;
}

/**
 * Custom control for the `service-links` option: add/remove links to other services and, per link,
 * edit the producer variables it imports with an optional alias. The list of services to link to is
 * fetched from `/services/types/<type>/links`; the variable names available for a given link are
 * fetched from `/services/types/<targetType>/link-variables?from=<serviceType>`. The produced value
 * is a list of {@link ServiceLinkRequest}. Registered via {@link provideCustomControl}.
 */
@Component({
  selector: 'app-service-links-control',
  imports: [ReactiveFormsModule, Input],
  templateUrl: './service-links-control.html',
})
export class ServiceLinksControl implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly destroyRef = inject(DestroyRef);

  readonly option = input.required<ConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);
  /** Part of the custom-control contract; unused by this control. */
  readonly model = input<Record<string, unknown>>({});
  /** The configured (consumer) service's type, used to look up linkable services and variables. */
  readonly serviceType = input.required<string>();

  /** Services this service may link to (id, name, type). */
  protected readonly candidates = signal<LinkableServiceResponse[]>([]);
  /** Display name/type per service id, resolved from candidates and any stored links. */
  protected readonly metaById = signal<Record<string, LinkMeta>>({});
  /** Available variables per target service type, fetched lazily and cached. */
  protected readonly variablesByType = signal<Record<string, LinkVariableResponse[]>>({});

  protected readonly links = this.fb.array<FormGroup>([]);
  protected readonly addSelection = this.fb.control('');
  protected readonly optionTitle = optionTitle;

  ngOnInit(): void {
    // Pre-fill from a stored value (editor). Stored links are ServiceReferenceResponse-shaped
    // ({ id, name, type, variables }); be lenient and also accept the emitted request shape.
    const stored = this.control().value;
    if (Array.isArray(stored)) {
      for (const item of stored as Array<Record<string, unknown>>) {
        const id = String(item['id'] ?? item['service'] ?? '');
        if (!id) {
          continue;
        }
        if (item['name'] || item['type']) {
          this.rememberMeta(id, String(item['name'] ?? id), String(item['type'] ?? ''));
        }
        const variables = Array.isArray(item['variables'])
          ? (item['variables'] as Array<{ name: string; alias?: string }>)
          : [];
        this.links.push(this.linkGroup(id, variables));
        this.ensureVariables(this.metaById()[id]?.type);
      }
    }

    this.links.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.sync());
    this.sync();

    this.serviceService.linkableServices(this.serviceType()).subscribe({
      next: (candidates) => {
        this.candidates.set(candidates);
        for (const candidate of candidates) {
          this.rememberMeta(candidate.id, candidate.name, candidate.type);
        }
        // A link's target type may only be known once the candidates load (wizard pre-fill).
        for (const id of this.links.controls.map(
          (group) => group.get('service')!.value as string,
        )) {
          this.ensureVariables(this.metaById()[id]?.type);
        }
      },
      error: () => this.candidates.set([]),
    });
  }

  protected linkGroups(): FormGroup[] {
    return this.links.controls as FormGroup[];
  }

  protected variableRows(linkGroup: FormGroup): FormGroup[] {
    return (linkGroup.get('variables') as FormArray).controls as FormGroup[];
  }

  /** Candidate services not already linked, for the "add link" dropdown. */
  protected availableToAdd(): LinkableServiceResponse[] {
    const linked = new Set(this.linkGroups().map((group) => group.get('service')!.value as string));
    return this.candidates().filter((candidate) => !linked.has(candidate.id));
  }

  protected linkTitle(linkGroup: FormGroup): string {
    const id = linkGroup.get('service')!.value as string;
    return this.metaById()[id]?.name ?? id;
  }

  /** Variable name choices for a link, from its target service type. */
  protected linkVariableChoices(linkGroup: FormGroup): LinkVariableResponse[] {
    const id = linkGroup.get('service')!.value as string;
    const type = this.metaById()[id]?.type;
    return (type && this.variablesByType()[type]) || [];
  }

  protected addLink(): void {
    const id = this.addSelection.value;
    if (!id) {
      return;
    }
    this.links.push(this.linkGroup(id, []));
    this.ensureVariables(this.metaById()[id]?.type);
    this.addSelection.setValue('');
  }

  protected removeLink(index: number): void {
    this.links.removeAt(index);
  }

  protected addVariable(linkGroup: FormGroup): void {
    (linkGroup.get('variables') as FormArray).push(this.variableGroup('', ''));
  }

  protected removeVariable(linkGroup: FormGroup, index: number): void {
    (linkGroup.get('variables') as FormArray).removeAt(index);
  }

  private linkGroup(
    service: string,
    variables: Array<{ name: string; alias?: string }>,
  ): FormGroup {
    return this.fb.group({
      service: this.fb.control(service),
      variables: this.fb.array(variables.map((v) => this.variableGroup(v.name, v.alias ?? ''))),
    });
  }

  private variableGroup(name: string, alias: string): FormGroup {
    return this.fb.group({ name: this.fb.control(name), alias: this.fb.control(alias) });
  }

  private rememberMeta(id: string, name: string, type: string): void {
    this.metaById.update((current) => ({ ...current, [id]: { name, type } }));
  }

  private ensureVariables(type: string | undefined): void {
    if (!type || this.variablesByType()[type]) {
      return;
    }
    // Mark as in-flight so concurrent links of the same type don't re-fetch.
    this.variablesByType.update((current) => ({ ...current, [type]: [] }));
    this.serviceService.linkVariables(type, this.serviceType()).subscribe({
      next: (variables) =>
        this.variablesByType.update((current) => ({ ...current, [type]: variables })),
      error: () => {},
    });
  }

  private sync(): void {
    const value: ServiceLinkRequest[] = [];
    for (const group of this.linkGroups()) {
      const service = (group.get('service')!.value ?? '') as string;
      if (!service) {
        continue;
      }
      const variables = this.variableRows(group)
        .map((row) => {
          const name = ((row.get('name')!.value ?? '') as string).trim();
          const alias = ((row.get('alias')!.value ?? '') as string).trim();
          return alias ? { name, alias } : { name };
        })
        .filter((variable) => variable.name);
      value.push({ service, variables });
    }
    this.control().setValue(value, { emitEvent: false });
  }
}
