import { Component, computed, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';
import { CopyButton } from '../copy-button/copy-button';

export const SECRET_MASK = '••••••••••••';

@Component({
  selector: 'blcks-secret-value',
  imports: [CopyButton],
  templateUrl: './secret-value.html',
  styleUrl: './secret-value.css',
})
export class SecretValue {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  readonly value = input.required<string>();
  readonly label = input.required<string>();

  protected readonly mask = SECRET_MASK;
  protected readonly shown = signal(false);

  protected readonly ariaLabel = computed(() => {
    const messages = this.t().common.secret;
    return this.translations.format(this.shown() ? messages.hideLabel : messages.showLabel, {
      label: this.label(),
    });
  });

  protected toggle(): void {
    this.shown.update((shown) => !shown);
  }
}
