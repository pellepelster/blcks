import { inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of, shareReplay } from 'rxjs';

import { InfoControllerService, InfoResponse } from './api';

/**
 * The installation's public facts, read once and shared. The endpoint is unauthenticated, so the
 * anonymous pages can name the addresses this installation hands out before anyone has an account.
 *
 * A failed read answers nothing rather than an error, because this is chrome and not content (see
 * doc/architecture/FRONTEND.md); a caller renders a placeholder for a fact it does not have.
 */
@Injectable({ providedIn: 'root' })
export class Info {
  private readonly response = toSignal(
    inject(InfoControllerService)
      .getInfo()
      .pipe(
        catchError(() => of<InfoResponse | undefined>(undefined)),
        shareReplay({ bufferSize: 1, refCount: false }),
      ),
  );

  /** The domain every generated address lives under, once the endpoint has answered. */
  rootDomain(): string | undefined {
    return this.response()?.rootDomain;
  }
}
