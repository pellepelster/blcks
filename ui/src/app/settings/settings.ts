import { Component } from '@angular/core';
import { SettingsList } from '@blcks/settings';

import { PageHeader } from '../page-header/page-header';

@Component({
  selector: 'blcks-settings',
  imports: [PageHeader, SettingsList],
  template: `
    <div class="page">
      <blcks-page-header title="Settings" subtitle="The same for all nodes of the cluster." />
      <blcks-settings-list />
    </div>
  `,
})
export class Settings {}
