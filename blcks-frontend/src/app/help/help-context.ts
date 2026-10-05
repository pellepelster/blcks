import { computed, Injectable, signal } from '@angular/core';

import { type HelpText } from '../i18n';

export const HELP_OPEN_STORAGE_KEY = 'blcks.help.open';

export interface TabHelp {
  label: string;
  help: HelpText;
}

@Injectable({ providedIn: 'root' })
export class HelpContext {
  private readonly openState = signal(readStoredOpen());

  readonly view = signal<HelpText | null>(null);
  readonly tab = signal<TabHelp | null>(null);

  readonly open = this.openState.asReadonly();

  readonly available = computed(() => this.view() !== null || this.tab() !== null);

  toggle(): void {
    this.set(!this.openState());
  }

  show(): void {
    this.set(true);
  }

  hide(): void {
    this.set(false);
  }

  private set(open: boolean): void {
    this.openState.set(open);
    storeOpen(open);
  }
}

function readStoredOpen(): boolean {
  try {
    return localStorage.getItem(HELP_OPEN_STORAGE_KEY) === 'true';
  } catch {
    return false;
  }
}

function storeOpen(open: boolean): void {
  try {
    localStorage.setItem(HELP_OPEN_STORAGE_KEY, String(open));
  } catch {}
}
