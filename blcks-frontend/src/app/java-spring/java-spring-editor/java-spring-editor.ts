import { Component, inject } from '@angular/core';

import { JavaSpringControllerService, JavaSpringPortRequest, ServiceLinkRequest } from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

/**
 * The editor for services of type `java-spring`: it hosts the generic {@link ServiceEditor} scoped
 * to the type, reading and saving through the java-spring endpoints.
 *
 * The jar selection, the ports, the logging switch, what the application exports, the environment
 * variables and the links are editable; the name is not. The
 * jar's bytes never travel through here: the artifact control uploads them itself, and saving
 * records which stored generation the service runs.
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
      // like metrics below: nothing selected is the empty string, not a dropped field
      artifact: (configuration['artifact'] as string | undefined) ?? '',
      ports: toPortRequests(configuration['ports']),
      structuredLogging: configuration['structuredLogging'] === true,
      // The empty string is a real answer here - it says export nothing - so it is posted rather
      // than dropped. Sent as undefined it would leave the stored setting alone, and the exporter
      // could be turned on but never off again.
      metrics: (configuration['metrics'] as string | undefined) ?? '',
      // Posted whole, empty included, for the same reason: an empty map takes the last variable
      // off the service, where a dropped field would leave the stored ones alone.
      environment: toEnvironment(configuration['environment']),
      links: toLinkRequests(configuration['links']),
    });
}

/** The key-value control's entries, name to value, as the endpoint takes them. */
function toEnvironment(environment: unknown): Record<string, string> {
  if (!environment || typeof environment !== 'object' || Array.isArray(environment)) {
    return {};
  }
  return Object.fromEntries(
    Object.entries(environment as Record<string, unknown>).map(([name, value]) => [
      name,
      value == null ? '' : String(value),
    ]),
  );
}

/** The link control's entries, as the endpoint takes them. */
function toLinkRequests(links: unknown): ServiceLinkRequest[] {
  if (!Array.isArray(links)) {
    return [];
  }
  return links.map((item: Record<string, unknown>) => ({
    service: String(item['service'] ?? ''),
    groups: Array.isArray(item['groups']) ? item['groups'].map(String) : [],
  }));
}

/** The list option's items, whose port is whatever string the number input holds. */
function toPortRequests(ports: unknown): JavaSpringPortRequest[] {
  if (!Array.isArray(ports)) {
    return [];
  }
  return ports.map((item: Record<string, unknown>) => ({
    port: Number(item['port']),
    protocol: String(item['protocol'] ?? ''),
    // the checkbox writes a real boolean; a row saved before it existed has none
    public: item['public'] === true,
  }));
}
