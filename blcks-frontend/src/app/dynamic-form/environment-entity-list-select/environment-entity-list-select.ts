import { Component, computed, inject, input, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormControl } from '@angular/forms';
import { catchError, combineLatest, map, of, switchMap } from 'rxjs';

import {
  DropdownChoice,
  EnvironmentEntityListConfigurationOption,
  ErrorMessageResponse,
} from '../../api';
import { Translations } from '../../i18n';
import { EntitySourceRegistry } from '../entity-source/entity-source-registry';
import { optionTitle } from '../wizard-form';

export interface EnvironmentEntityValue {
  entity: string;
  environment: string;
}

interface ChoicesState {
  entities?: DropdownChoice[];
  environments?: DropdownChoice[];
  missing?: boolean;
  error?: boolean;
}

@Component({
  selector: 'blcks-environment-entity-list-select',
  templateUrl: './environment-entity-list-select.html',
})
export class EnvironmentEntityListSelect {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly registry = inject(EntitySourceRegistry);

  readonly option = input.required<EnvironmentEntityListConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  private readonly revision = signal(0);

  protected readonly title = computed(() => optionTitle(this.option()));

  protected readonly noSource = computed(() => {
    console.error(`no entity source registered for '${this.option().entity}'`);
    return this.t().dynamicForm.entityList.noSource;
  });

  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field.startsWith(this.option().attribute)),
  );

  protected readonly state = toSignal<ChoicesState>(
    toObservable(computed(() => this.option().entity)).pipe(
      switchMap((entity) => {
        const entities = this.registry.resolve(entity);
        const environments = this.registry.resolve(ENVIRONMENTS);
        if (!entities || !environments) {
          return of({ missing: true });
        }
        return combineLatest([entities.choices(), environments.choices()]).pipe(
          map(([entityChoices, environmentChoices]) => ({
            entities: entityChoices,
            environments: environmentChoices,
          })),
          catchError(() => of({ error: true })),
        );
      }),
    ),
  );

  protected readonly rows = computed<EnvironmentEntityValue[]>(() => {
    this.revision();
    const value = this.control().value;
    return Array.isArray(value) ? (value as EnvironmentEntityValue[]) : [];
  });

  protected entityChoices(index: number): DropdownChoice[] {
    const taken = new Set(this.rows().map((row, at) => (at === index ? '' : row.entity)));
    return (this.state()?.entities ?? []).filter((choice) => !taken.has(choice.name));
  }

  protected add(): void {
    this.write([...this.rows(), { entity: '', environment: '' }]);
  }

  protected remove(index: number): void {
    this.write(this.rows().filter((_, at) => at !== index));
  }

  protected setEntity(index: number, event: Event): void {
    const entity = (event.target as HTMLSelectElement).value;
    this.write(this.rows().map((row, at) => (at === index ? { ...row, entity } : row)));
  }

  protected setEnvironment(index: number, event: Event): void {
    const environment = (event.target as HTMLSelectElement).value;
    this.write(this.rows().map((row, at) => (at === index ? { ...row, environment } : row)));
  }

  private write(rows: EnvironmentEntityValue[]): void {
    this.control().setValue(rows);
    this.control().markAsDirty();
    this.revision.update((value) => value + 1);
  }
}

const ENVIRONMENTS = 'environments';
