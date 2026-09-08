import { Component, signal } from '@angular/core';

import { ServerTypePicker, type ServerTypeOption } from '../shared';

const SERVER_TYPES: ServerTypeOption[] = [
  {
    id: '11111111-1111-1111-1111-111111111111',
    name: 'cx23',
    providerType: 'hetzner-cloud',
    cpus: 2,
    memory: 4096,
    diskSize: 40,
    diskType: 'nvme',
  },
  {
    id: '22222222-2222-2222-2222-222222222222',
    name: 'cx33',
    providerType: 'hetzner-cloud',
    cpus: 4,
    memory: 8192,
    diskSize: 80,
    diskType: 'nvme',
  },
  {
    id: '33333333-3333-3333-3333-333333333333',
    name: 'small',
    providerType: 'hetzner-cloud',
    cpus: 1,
    memory: 2048,
    diskSize: 20,
    diskType: 'nvme',
  },
  // the same name under another provider: what is picked is the id, never the name
  {
    id: '44444444-4444-4444-4444-444444444444',
    name: 'small',
    providerType: 'libvirt',
    cpus: 2,
    memory: 2048,
    diskSize: 20,
    diskType: 'ssd',
  },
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
