import { Component, computed, inject, input, output } from '@angular/core';

import { Translations } from '../../i18n';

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
  label: string;
  serverTypes: ServerTypeOption[];
}

/**
 * Server types as one `<select>`, grouped by provider. Every place that asks for a server type
 * uses it, so the deployment wizard and the deploy dialog offer the same control.
 *
 * The host owns the selection state: the picker renders the chosen id and reports each change,
 * including the empty choice, which is what the placeholder option reports as `null`.
 */
@Component({
  selector: 'blcks-server-type-picker',
  templateUrl: './server-type-picker.html',
})
export class ServerTypePicker {
  readonly serverTypes = input.required<ServerTypeOption[]>();
  readonly selectedId = input<string | null>(null);

  /** The id of the `<select>`, which is what the host's `<label for>` points at. */
  readonly inputId = input.required<string>();

  /** The first option, shown while nothing is chosen, such as "Select a server type". */
  readonly placeholder = input.required<string>();

  /** Whether the control is the small one; a dialog uses it, a wizard step does not. */
  readonly small = input(false);

  readonly serverTypeSelected = output<ServerTypeOption | null>();

  private readonly translations = inject(Translations);

  /**
   * One group per provider, keyed by the provider name. The name is unique and never empty, so
   * two providers of one type are two groups, which the provider type alone could not tell apart.
   * The group is labelled with the provider's description - the words a tenant knows the provider
   * by - and with its name only where it has none.
   */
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

  /** What one option reads: the name of the type, then what it gives. */
  protected label(serverType: ServerTypeOption): string {
    const vcpus = this.translations.plural(
      this.translations.messages().common.vcpus,
      serverType.cpus,
    );
    return `${serverType.name} · ${vcpus} · ${formatMemory(serverType.memory)} · ${formatDisk(serverType)}`;
  }

  /** Reports the type of [id], or `null` for the placeholder option. */
  protected pick(id: string): void {
    this.serverTypeSelected.emit(this.serverTypes().find((type) => type.id === id) ?? null);
  }
}
