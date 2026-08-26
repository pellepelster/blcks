import { Component, inject } from '@angular/core';

import { JavaSpringControllerService, JavaSpringPortRequest } from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

/**
 * Editor for services of type `java-spring`: hosts the generic {@link ServiceEditor} scoped to
 * the type, reading and saving through the java-spring endpoints.
 *
 * The jar selection, the ports and the logging switch are editable - the name is immutable. The
 * jar's bytes never travel through here: the artifact control uploads them to the artifacts
 * endpoint itself, and saving only records which of the stored generations the service runs.
 */
@Component({
  selector: 'blcks-java-spring-editor',
  imports: [ServiceEditor],
  templateUrl: './java-spring-editor.html',
})
export class JavaSpringEditor {
  private readonly javaSpringService = inject(JavaSpringControllerService);

  protected readonly loadService: ServiceLoader = (id) =>
    this.javaSpringService.getJavaSpringService(id);

  protected readonly saveService: ServiceSaver = (id, configuration) =>
    this.javaSpringService.updateJavaSpringService(id, {
      artifact: (configuration['artifact'] as string) || undefined,
      ports: toPortRequests(configuration['ports']),
      structuredLogging: configuration['structuredLogging'] === true,
    });
}

/** The list option's items, whose port is whatever string the number input holds. */
function toPortRequests(ports: unknown): JavaSpringPortRequest[] {
  if (!Array.isArray(ports)) {
    return [];
  }
  return ports.map((item: Record<string, unknown>) => ({
    port: Number(item['port']),
    protocol: String(item['protocol'] ?? ''),
  }));
}
