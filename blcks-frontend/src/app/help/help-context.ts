import { computed, Injectable, signal } from '@angular/core';

import { type HelpText } from '../i18n';

/** Where the reader's choice to keep the help open is remembered. */
export const HELP_OPEN_STORAGE_KEY = 'blcks.help.open';

/** The active tab's section of the drawer: the tab's name and what it explains. */
export interface TabHelp {
  label: string;
  help: HelpText;
}

/**
 * What the help drawer shows, and whether it is open. The drawer lives in the app shell and
 * knows no page; a page declares its help here and never renders it.
 *
 * - `blcks-page-header` sets {@link view} from its `help` input and clears it when it leaves.
 * - `blcks-tab-nav` sets {@link tab} for the tab whose route is active and clears it when it
 *   leaves.
 * - The drawer, the header's toggle, the `?` shortcut and an empty state's help link all go
 *   through {@link toggle}, {@link show} and {@link hide}.
 *
 * The open state is one flag in local storage, so a reader who keeps the help open keeps it
 * across views and reloads, and everyone else never sees it. Storage that throws - private mode,
 * blocked cookies - leaves the drawer closed.
 */
@Injectable({ providedIn: 'root' })
export class HelpContext {
  private readonly openState = signal(readStoredOpen());

  readonly view = signal<HelpText | null>(null);
  readonly tab = signal<TabHelp | null>(null);

  /** Whether the drawer is open; the shell renders it when this is true. */
  readonly open = this.openState.asReadonly();

  /** Whether the page on screen declared any help: the header's toggle is drawn only then. */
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
  } catch {
    // Private mode or blocked cookies - the choice just will not survive a reload.
  }
}
