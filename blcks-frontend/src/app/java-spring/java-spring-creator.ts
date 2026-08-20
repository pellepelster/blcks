import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { JavaSpringControllerService, JavaSpringResponse } from '../api';
import { ServiceCreator } from '../services/service-creator';

/**
 * Creates services of type `java-spring` through the java-spring endpoint, whose typed
 * request takes the name and nothing else - the name is all such a service is made of.
 * Registered in blcks.config.ts via `provideServiceCreator`.
 */
@Injectable({ providedIn: 'root' })
export class JavaSpringCreator implements ServiceCreator {
  private readonly javaSpringService = inject(JavaSpringControllerService);

  create(name: string): Observable<JavaSpringResponse> {
    return this.javaSpringService.createJavaSpringService({ name });
  }
}
