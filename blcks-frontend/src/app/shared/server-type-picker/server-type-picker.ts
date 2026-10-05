import { Component, computed, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

import { formatDisk, formatMemory } from '../format';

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
  label: string;
  serverTypes: ServerTypeOption[];
}

@Component({
  selector: 'blcks-server-type-picker',
  templateUrl: './server-type-picker.html',
})
export class ServerTypePicker {
  readonly serverTypes = input.required<ServerTypeOption[]>();
  readonly selectedId = input<string | null>(null);

  readonly inputId = input.required<string>();

  readonly placeholder = input.required<string>();

  readonly small = input(false);

  readonly serverTypeSelected = output<ServerTypeOption | null>();

  private readonly translations = inject(Translations);

  protected readonly groups = computed<ProviderGroup[]>(() => {
    const byProvider = new Map<string, ProviderGroup>();
    for (const serverType of this.serverTypes()) {
      const group = byProvider.get(serverType.providerName) ?? {
        providerName: serverType.providerName,
        label: serverType.providerDescription || serverType.providerName,
        serverTypes: [],
      };
      group.serverTypes.push(serverType);
      byProvider.set(serverType.providerName, group);
    }
    return [...byProvider.values()].sort((a, b) => a.providerName.localeCompare(b.providerName));
  });

  protected label(serverType: ServerTypeOption): string {
    const vcpus = this.translations.plural(
      this.translations.messages().common.vcpus,
      serverType.cpus,
    );
    return `${serverType.name} · ${vcpus} · ${formatMemory(serverType.memory)} · ${formatDisk(serverType)}`;
  }

  protected pick(id: string): void {
    this.serverTypeSelected.emit(this.serverTypes().find((type) => type.id === id) ?? null);
  }
}
