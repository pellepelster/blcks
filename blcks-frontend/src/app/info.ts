import { inject, Injectable } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of, shareReplay } from 'rxjs';

import { InfoControllerService, InfoResponse } from './api';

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

  rootDomain(): string | undefined {
    return this.response()?.rootDomain;
  }
}
