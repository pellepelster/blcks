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

/** One assignment as the bound control holds it: the entity's id and the environment's. */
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

/**
 * Control for an `environmententitylist` option: rows of "this entity, in that environment" -
 * the pages editor's domains, for example, each row a domain and the environment it is served
 * in. Both halves are generic: what is pickable comes from the {@link EntitySource} registered
 * for the option's `entity` key and from the one registered for `environments`, so a service
 * type gets this control by declaring the option and nothing else.
 *
 * An entity is offered in one row only - the same domain cannot be served in two environments -
 * so the picker of a row leaves out what the other rows already took.
 */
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

  /** Bumped on every write, so the rows recompute off the control's non-signal value. */
  private readonly revision = signal(0);

  protected readonly title = computed(() => optionTitle(this.option()));

  /** A registration the frontend forgot, named the way the entity list names its own. */
  protected readonly noSource = computed(() =>
    this.translations.format(this.t().dynamicForm.entityList.noSource, {
      entity: this.option().entity,
    }),
  );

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

  /** What the row at [index] may pick: everything the other rows did not take. */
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

/** The entity key the environment half is always resolved through. */
const ENVIRONMENTS = 'environments';
