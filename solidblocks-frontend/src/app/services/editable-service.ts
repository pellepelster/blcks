import { Observable } from 'rxjs';

/**
 * What the generic {@link ServiceEditor}/{@link ServiceView} need from a loaded
 * service, regardless of which endpoint serves it: the promoted name/type plus
 * the flat configuration attributes the form is populated from. Type-specific
 * responses (e.g. `PageResponse`) are structural supersets.
 */
export interface EditableService {
  name: string;
  type: string;
  [attribute: string]: unknown;
}

/** Loads the service to edit/view; defaults to the generic /services endpoint. */
export type ServiceLoader = (id: string) => Observable<EditableService>;

/** Persists the edited configuration; defaults to the generic /services endpoint. */
export type ServiceSaver = (
  id: string,
  configuration: Record<string, unknown>,
) => Observable<unknown>;
