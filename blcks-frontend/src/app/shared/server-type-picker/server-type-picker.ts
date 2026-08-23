import { Component, computed, input, output } from '@angular/core';

import { FailedImages } from '../failed-images';
import { formatDisk, formatMemory } from '../format';

/** Structural view of a server type; the generated ServerTypeResponse satisfies it. */
export interface ServerTypeOption {
  id: string;
  name: string;
  providerType: string;
  cpus: number;
  memory: number;
  diskSize: number;
  diskType: string;
}

interface ProviderGroup {
  providerType: string;
  serverTypes: ServerTypeOption[];
}

/**
 * Server types as selectable options, one card per provider type. The host owns the
 * selection state; the picker only renders it and reports clicks.
 */
@Component({
  selector: 'blcks-server-type-picker',
  templateUrl: './server-type-picker.html',
  styleUrl: './server-type-picker.css',
})
export class ServerTypePicker {
  readonly serverTypes = input.required<ServerTypeOption[]>();
  readonly selected = input<ServerTypeOption | null>(null);

  readonly serverTypeSelected = output<ServerTypeOption>();

  protected readonly logos = new FailedImages();

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  protected readonly groups = computed<ProviderGroup[]>(() => {
    const byProvider = new Map<string, ServerTypeOption[]>();
    for (const serverType of this.serverTypes()) {
      const group = byProvider.get(serverType.providerType) ?? [];
      group.push(serverType);
      byProvider.set(serverType.providerType, group);
    }
    return [...byProvider.entries()]
      .map(([providerType, serverTypes]) => ({ providerType, serverTypes }))
      .sort((a, b) => a.providerType.localeCompare(b.providerType));
  });

  protected logoUrl(providerType: string): string {
    return `providers/${providerType}.png`;
  }
}
