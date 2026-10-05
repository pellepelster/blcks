import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { JavaSpringControllerService, JavaSpringResponse } from '../api';
import { type Messages } from '../i18n';
import { ServiceTypeView } from '../services/service-type-view';

@Injectable()
export class JavaSpringTypeView implements ServiceTypeView<JavaSpringResponse> {
  private readonly javaSpringService = inject(JavaSpringControllerService);

  readonly type = 'java-spring';

  readonly hasVersionHistory = true;

  load(id: string): Observable<JavaSpringResponse> {
    return this.javaSpringService.getJavaSpringService(id);
  }

  errorText(messages: Messages): string {
    return messages.javaSpring.view.errorText;
  }
}
