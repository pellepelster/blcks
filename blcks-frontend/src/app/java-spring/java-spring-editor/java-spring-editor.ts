import { Component, inject } from '@angular/core';

import { JavaSpringControllerService, JavaSpringPortRequest, ServiceLinkRequest } from '../../api';
import { ServiceEditor } from '../../services/service-editor/service-editor';
import { ServiceLoader, ServiceSaver } from '../../services/editable-service';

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
      artifact: (configuration['artifact'] as string | undefined) ?? '',
      ports: toPortRequests(configuration['ports']),
      structuredLogging: configuration['structuredLogging'] === true,
      metrics: (configuration['metrics'] as string | undefined) ?? '',
      environment: toEnvironment(configuration['environment']),
      links: toLinkRequests(configuration['links']),
    });
}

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

function toLinkRequests(links: unknown): ServiceLinkRequest[] {
  if (!Array.isArray(links)) {
    return [];
  }
  return links.map((item: Record<string, unknown>) => ({
    service: String(item['service'] ?? ''),
    groups: Array.isArray(item['groups']) ? item['groups'].map(String) : [],
  }));
}

function toPortRequests(ports: unknown): JavaSpringPortRequest[] {
  if (!Array.isArray(ports)) {
    return [];
  }
  return ports.map((item: Record<string, unknown>) => ({
    port: Number(item['port']),
    protocol: String(item['protocol'] ?? ''),
    public: item['public'] === true,
  }));
}
