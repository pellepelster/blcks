import { inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of, shareReplay } from 'rxjs';

import { WhoamiControllerService, WhoamiResponse } from './api';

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
