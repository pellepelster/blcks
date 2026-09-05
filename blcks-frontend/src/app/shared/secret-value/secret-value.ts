import { Component, computed, inject, input, signal } from '@angular/core';

import { Translations } from '../../i18n';
import { CopyButton } from '../copy-button/copy-button';

/** What a hidden secret reads as. A fixed width, so the mask says nothing about the length. */
const MASK = '••••••••••••';

/**
 * A secret as a value in a list: hidden until the reader asks for it, with the copy action beside
 * it. A password on screen is read by whoever is behind the reader or watching the shared screen,
 * and most of the time the reader wants it in the clipboard rather than in their eyes - so copying
 * works while it is still hidden.
 *
 * [label] names the secret for the two actions ("the password"), the way {@link CopyButton} takes
 * it. The element that holds the value is only offered to the copy action while it is shown: the
 * fallback of that action selects the text on screen, and selecting a row of dots hands over dots.
 */
@Component({
  selector: 'blcks-secret-value',
  imports: [CopyButton],
  templateUrl: './secret-value.html',
  styleUrl: './secret-value.css',
})
export class SecretValue {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;

  /** The secret itself; always the value that is copied, whether it is shown or not. */
  readonly value = input.required<string>();
  /** What the secret is, for the labels of the two actions ("the password"). */
  readonly label = input.required<string>();

  protected readonly mask = MASK;
  protected readonly shown = signal(false);

  /** "Show the password" until it is shown, "Hide the password" after. */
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
