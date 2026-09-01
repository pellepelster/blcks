import { inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of, shareReplay } from 'rxjs';

import { WhoamiControllerService, WhoamiResponse } from './api';

/**
 * Who the console is signed in as, read once and shared. The sidebar and the home page both
 * show it, and each used to ask for it, so a visit to `/home` sent the same request twice.
 *
 * A failed read is a signed-out answer rather than an error: this is chrome, not content -
 * see doc/architecture/FRONTEND.md. `authenticated` alone decides what the sidebar renders;
 * the name and the tenant are what it renders once it does.
 */
@Injectable({ providedIn: 'root' })
export class Whoami {
  private readonly response = toSignal(
    inject(WhoamiControllerService)
      .whoami()
      .pipe(
        catchError(() => of<WhoamiResponse>({ authenticated: false })),
        shareReplay({ bufferSize: 1, refCount: false }),
      ),
  );

  username(): string | undefined {
    return this.response()?.username;
  }

  tenant(): string | undefined {
    return this.response()?.tenant;
  }
}
