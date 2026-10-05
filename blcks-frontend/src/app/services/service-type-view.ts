import { InjectionToken } from '@angular/core';
import { Observable } from 'rxjs';

import { ServiceCapabilitiesResponse } from '../api';
import { type Messages } from '../i18n';
import { EditableService } from './editable-service';

export interface ViewableService {
  id: string;
  name: string;
  type: string;
  capabilities: ServiceCapabilitiesResponse;
  created?: string;
  updated?: string;
}

export interface ServiceTypeView<T extends ViewableService = ViewableService> {
  readonly type: string;
  load(id: string): Observable<T>;
  forConfiguration?(service: T): EditableService;
  readonly hasVersionHistory?: boolean;
  errorText(messages: Messages): string;
}

export const SERVICE_TYPE_VIEW = new InjectionToken<ServiceTypeView>('SERVICE_TYPE_VIEW');
