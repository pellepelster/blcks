import { Component, computed, inject, input } from '@angular/core';

import { Translations } from '../../i18n';

@Component({
  selector: 'blcks-resource-list-body',
  templateUrl: './resource-list-body.html',
})
export class ResourceListBody {
  protected readonly t = inject(Translations).messages;

  readonly loading = input(false);
  readonly error = input(false);
  readonly empty = input(false);
  readonly errorText = input<string>();
  readonly emptyText = input<string>();

  protected readonly errorMessage = computed(
    () => this.errorText() ?? this.t().common.list.errorText,
  );
  protected readonly emptyMessage = computed(
    () => this.emptyText() ?? this.t().common.list.emptyText,
  );
}
