import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { JavaSpringControllerService, JavaSpringResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

@Injectable({ providedIn: 'root' })
export class JavaSpringCreator implements ServiceCreator {
  private readonly javaSpringService = inject(JavaSpringControllerService);

  create(name: string): Observable<JavaSpringResponse> {
    return this.javaSpringService.createJavaSpringService({ name });
  }
}
