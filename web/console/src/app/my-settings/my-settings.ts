import { Component } from '@angular/core';
import { OwnSettings } from '@blcks/settings';

import { PageHeader } from '../page-header/page-header';

/** What administrators can change for themselves, like all other users. */
@Component({
  selector: 'blcks-my-settings',
  imports: [OwnSettings, PageHeader],
  template: `
    <blcks-page-header title="My settings" subtitle="Only for you, on all nodes" />
    <blcks-own-settings />
  `,
})
export class MySettings {}
