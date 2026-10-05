import { Component, computed, inject, input } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { catchError, map, of, switchMap } from 'rxjs';

import { DropdownChoice, ErrorMessageResponse } from '../../api';
import { Translations } from '../../i18n';
import { EntitySourceRegistry } from '../entity-source/entity-source-registry';
import { TagSelect } from '../tag-select/tag-select';

interface EntityChoicesState {
  choices?: DropdownChoice[];
  missing?: boolean;
  error?: boolean;
}

@Component({
  selector: 'blcks-entity-list-select',
  imports: [ReactiveFormsModule, TagSelect],
  template: `
    @if (state()?.missing) {
      <div class="alert alert-warning mb-0" role="alert">{{ noSource() }}</div>
    } @else if (state()?.error) {
      <div class="alert alert-danger mb-0" role="alert">{{ loadFailed() }}</div>
    } @else if (state()?.choices; as choices) {
      <blcks-tag-select
        [label]="label()"
        [description]="description()"
        [field]="field()"
        [choices]="choices"
        [required]="required()"
        [formControl]="control()"
        [errors]="errors()"
      />
    } @else {
      <p class="text-muted mb-0">{{ t().common.loading }}</p>
    }
  `,
})
export class EntityListSelect {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  private readonly registry = inject(EntitySourceRegistry);

  readonly label = input.required<string>();
  readonly description = input('');
  readonly field = input.required<string>();
  readonly entity = input.required<string>();
  readonly required = input(false);
  readonly control = input.required<FormControl>();
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly noSource = computed(() => {
    console.error(`no entity source registered for '${this.entity()}'`);
    return this.t().dynamicForm.entityList.noSource;
  });

  protected readonly loadFailed = computed(() =>
    this.translations.format(this.t().dynamicForm.entityList.loadFailed, { label: this.label() }),
  );

  protected readonly state = toSignal<EntityChoicesState>(
    toObservable(this.entity).pipe(
      switchMap((entity) => {
        const source = this.registry.resolve(entity);
        if (!source) {
          return of({ missing: true });
        }
        return source.choices().pipe(
          map((choices) => ({ choices })),
          catchError(() => of({ error: true })),
        );
      }),
    ),
  );
}
