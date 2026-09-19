import { Component, computed, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

import { FailedImages } from '../failed-images';
import { formatDisk, formatMemory } from '../format';

/** Structural view of a server type; the generated ServerTypeResponse satisfies it. */
export interface ServerTypeOption {
  id: string;
  name: string;
  providerName: string;
  providerType: string;
  providerDescription?: string;
  cpus: number;
  memory: number;
  diskSize: number;
  diskType: string;
}

interface ProviderGroup {
  providerName: string;
  providerType: string;
  providerDescription?: string;
  serverTypes: ServerTypeOption[];
}

/**
 * Server types as selectable options, one card per provider. The host owns the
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

  private readonly translations = inject(Translations);

  /** The logo stands beside the provider's name, so its alt text is empty rather than a repeat. */
  protected readonly logos = new FailedImages();

  /** "2 vCPUs", counted in the catalog of the reader's language. */
  protected vcpus(count: number): string {
    return this.translations.plural(this.translations.messages().common.vcpus, count);
  }

  protected readonly formatMemory = formatMemory;
  protected readonly formatDisk = formatDisk;

  /**
   * One group per provider, keyed by the provider name. The name is unique and never empty, so
   * two providers of one type are two cards, which the provider type alone could not tell apart.
   */
  protected readonly groups = computed<ProviderGroup[]>(() => {
    const byProvider = new Map<string, ProviderGroup>();
    for (const serverType of this.serverTypes()) {
      const group = byProvider.get(serverType.providerName) ?? {
        providerName: serverType.providerName,
        providerType: serverType.providerType,
        providerDescription: serverType.providerDescription,
        serverTypes: [],
      };
      group.serverTypes.push(serverType);
      byProvider.set(serverType.providerName, group);
    }
    return [...byProvider.values()].sort((a, b) => a.providerName.localeCompare(b.providerName));
  });

  protected logoUrl(providerType: string): string {
    return `providers/${providerType}.png`;
  }
}
