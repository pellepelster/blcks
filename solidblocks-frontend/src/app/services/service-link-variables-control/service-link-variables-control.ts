import { Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';

import {
  ConfigurationOption,
  ErrorMessageResponse,
  LinkableServiceVariablesResponse,
  ServicesControllerService,
} from '../../api';
import { Input, optionTitle } from '../../dynamic-form';

/** One produced entry: a linked service's variable, with an optional name override. */
interface LinkVar {
  link: string;
  variable: string;
  name?: string;
}

/**
 * Custom control for the `service-link-variables` option: an environment-variable-style editor where
 * each row's key is a grouped dropdown (optgroup per linkable service, option per offered variable)
 * fetched from `/services/types/<type>/link-variables`, and the value is an optional name override.
 * The produced value is a list of `{ link, variable, name? }`. Registered via {@link provideCustomControl}.
 */
@Component({
  selector: 'app-service-link-variables-control',
  imports: [ReactiveFormsModule, Input],
  templateUrl: './service-link-variables-control.html',
})
export class ServiceLinkVariablesControl implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly serviceService = inject(ServicesControllerService);
  private readonly destroyRef = inject(DestroyRef);

  readonly option = input.required<ConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);
  /** Part of the custom-control contract; unused by this control. */
  readonly model = input<Record<string, unknown>>({});
  readonly serviceType = input.required<string>();

  protected readonly groups = signal<LinkableServiceVariablesResponse[]>([]);
  protected readonly rows = this.fb.array<FormGroup>([]);
  protected readonly optionTitle = optionTitle;

  ngOnInit(): void {
    // Pre-fill rows from a stored value (editor).
    const stored = this.control().value;
    if (Array.isArray(stored)) {
      for (const item of stored as LinkVar[]) {
        this.rows.push(this.rowGroup(`${item.link}::${item.variable}`, item.name ?? ''));
      }
    }
    // Mirror the rows into the bound control as the produced `{ link, variable, name? }` list.
    this.rows.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.sync());
    this.sync();

    this.serviceService.linkVariables(this.serviceType()).subscribe({
      next: (groups) => this.groups.set(groups),
      error: () => this.groups.set([]),
    });
  }

  protected rowGroups(): FormGroup[] {
    return this.rows.controls as FormGroup[];
  }

  protected add(): void {
    this.rows.push(this.rowGroup('', ''));
  }

  protected remove(index: number): void {
    this.rows.removeAt(index);
  }

  private rowGroup(selection: string, name: string): FormGroup {
    return this.fb.group({ selection: this.fb.control(selection), name: this.fb.control(name) });
  }

  private sync(): void {
    const value: LinkVar[] = [];
    for (const row of this.rowGroups()) {
      const selection = (row.get('selection')!.value ?? '') as string;
      if (!selection) {
        continue;
      }
      const [link, variable] = selection.split('::');
      const name = (row.get('name')!.value ?? '') as string;
      value.push(name ? { link, variable, name } : { link, variable });
    }
    this.control().setValue(value, { emitEvent: false });
  }
}
