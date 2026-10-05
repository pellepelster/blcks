import { Component, signal } from '@angular/core';
import { of } from 'rxjs';

import { WhoamiControllerService } from '../api';
import { Auth } from '../auth/auth';
import { SideBar } from '../side-bar/side-bar';
import { Whoami } from '../whoami';

@Component({
  selector: 'blcks-side-bar-stories',
  imports: [SideBar],
  providers: [
    { provide: Auth, useValue: { authenticated: signal(true), logout: () => {} } },
    {
      provide: WhoamiControllerService,
      useValue: {
        whoami: () => of({ authenticated: true, username: 'anna.meyer', tenant: 'wuphf' }),
      },
    },
    Whoami,
  ],
  template: `
    <div class="d-flex">
      <blcks-side-bar />
      <div class="story-main flex-fill p-3" data-story="side-bar-content">
        <h5>Content beside or below the side bar</h5>
        <div class="card table-responsive" data-story="wide-table">
          <table class="table align-middle mb-0">
            <thead>
              <tr>
                @for (column of columns; track column) {
                  <th scope="col" class="label-mono text-nowrap">{{ column }}</th>
                }
              </tr>
            </thead>
            <tbody>
              <tr>
                @for (column of columns; track column) {
                  <td class="text-nowrap">value of {{ column }}</td>
                }
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  `,
  styles: `
    .story-main {
      min-width: 0;
    }

    @media (max-width: 991.98px) {
      .story-main {
        padding-top: calc(var(--app-topbar-height) + 1rem) !important;
      }
    }
  `,
})
export class SideBarStories {
  protected readonly columns = [
    'Name',
    'Provisioner status',
    'Health',
    'Environment',
    'Server type',
    'Created',
    'Updated',
  ];
}
