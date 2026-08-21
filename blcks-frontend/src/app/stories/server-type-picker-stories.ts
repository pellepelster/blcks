import { Component, signal } from '@angular/core';

import { ServerTypePicker, type ServerTypeOption } from '../shared';

const SERVER_TYPES: ServerTypeOption[] = [
  {
    name: 'cx23',
    providerType: 'hetzner-cloud',
    cpus: 2,
    memory: 4096,
    diskSize: 40,
    diskType: 'nvme',
  },
  {
    name: 'cx33',
    providerType: 'hetzner-cloud',
    cpus: 4,
    memory: 8192,
    diskSize: 80,
    diskType: 'nvme',
  },
  { name: 'small', providerType: 'libvirt', cpus: 2, memory: 2048, diskSize: 20, diskType: 'ssd' },
];

/** Visual story for the shared server type picker, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-server-type-picker-stories',
  imports: [ServerTypePicker],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="server-type-picker">
        <blcks-server-type-picker
          [serverTypes]="serverTypes"
          [selected]="selected()"
          (serverTypeSelected)="selected.set($event)"
        />
      </section>
    </div>
  `,
})
export class ServerTypePickerStories {
  protected readonly serverTypes = SERVER_TYPES;
  protected readonly selected = signal<ServerTypeOption | null>(null);
}
