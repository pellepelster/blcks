import { DOCUMENT, inject, Injectable } from '@angular/core';

import { environment } from '../../environments/environment';
import type { Environment } from '../../environments/environment.type';

export const CHAT_SCRIPT_ID = 'blcks-tawk';

interface TawkWindow {
  Tawk_API?: object;
  Tawk_LoadStart?: Date;
}

@Injectable({ providedIn: 'root' })
export class ChatWidget {
  private readonly document = inject(DOCUMENT);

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
