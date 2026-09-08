import { InjectionToken } from '@angular/core';
import { Observable } from 'rxjs';

import { ServiceCapabilitiesResponse } from '../api';
import { type Messages } from '../i18n';
import { EditableService } from './editable-service';

/** What every type's service response carries, and what the view shell reads off it. */
export interface ViewableService {
  id: string;
  name: string;
  type: string;
  capabilities: ServiceCapabilitiesResponse;
  created?: string;
  updated?: string;
}

/**
 * What a service type's view needs from the type: where its service is read, how the read-only
 * configuration tab sees it, whether older versions have a page of their own, and the words
 * for a read that failed. Provided on the type's `:id` route (see `serviceViewRoute`), so the
 * shared shell, store and tabs under that route resolve it without knowing the type.
 */
export interface ServiceTypeView<T extends ViewableService = ViewableService> {
  /** The type this describes; also what addresses its routes. */
  readonly type: string;
  /** Reads the service through the type's own endpoint, whose response carries its attributes. */
  load(id: string): Observable<T>;
  /**
   * What the read-only configuration tab renders. The type's response is the default; a type
   * whose attributes hold references flattens them to what a reader can read (a page's domains
   * to "name → environment").
   */
  forConfiguration?(service: T): EditableService;
  /** Whether an older configuration version has a page of its own at `:id/versions/:version`. */
  readonly hasVersionHistory?: boolean;
  /** Names what failed when the service cannot be read (FRONTEND.md, "The error text names what failed"). */
  errorText(messages: Messages): string;
}

export const SERVICE_TYPE_VIEW = new InjectionToken<ServiceTypeView>('SERVICE_TYPE_VIEW');
