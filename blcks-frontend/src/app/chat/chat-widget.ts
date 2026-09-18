import { DOCUMENT, inject, Injectable } from '@angular/core';

import { environment } from '../../environments/environment';
import type { Environment } from '../../environments/environment.type';

/** The id of the script element, so a second start finds the first one. */
export const CHAT_SCRIPT_ID = 'blcks-tawk';

/** The two globals Tawk's embed script reads when it starts. */
interface TawkWindow {
  Tawk_API?: object;
  Tawk_LoadStart?: Date;
}

/**
 * Loads the Tawk.to chat widget, the same way Tawk's embed snippet does, but from the bundle: the
 * console carries no inline script, so the snippet cannot go into `index.html`. The widget draws
 * itself over every page and keeps across navigation, so it is loaded once, from the app shell.
 *
 * Nothing about the reader is handed to Tawk: no name, no email, no `Tawk_API.visitor`. Consent
 * is part of Tawk's own chat.
 */
@Injectable({ providedIn: 'root' })
export class ChatWidget {
  private readonly document = inject(DOCUMENT);

  /** Adds the embed script once; does nothing when [config] is null or the script is there. */
  load(config: Environment['tawk'] = environment.tawk): void {
    if (!config || this.document.getElementById(CHAT_SCRIPT_ID)) {
      return;
    }

    const window = this.document.defaultView as (Window & TawkWindow) | null;
    if (window) {
      window.Tawk_API = window.Tawk_API || {};
      window.Tawk_LoadStart = new Date();
    }

    const script = this.document.createElement('script');
    script.id = CHAT_SCRIPT_ID;
    script.async = true;
    script.src = `https://embed.tawk.to/${config.propertyId}/${config.widgetId}`;
    script.charset = 'UTF-8';
    script.setAttribute('crossorigin', '*');
    this.document.head.appendChild(script);
  }
}
