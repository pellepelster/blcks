import { Component } from '@angular/core';

import { SecretValue } from '../shared';

/** Visual story for the shared secret value, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-secret-value-stories',
  imports: [SecretValue],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="secret-value">
        <div class="card">
          <div class="card-body">
            <dl class="detail-list">
              <dt class="label-mono">User</dt>
              <dd class="font-mono">rds</dd>

              <dt class="label-mono">Password</dt>
              <dd>
                <blcks-secret-value [value]="'hunter2-hunter2'" label="the password" />
              </dd>
            </dl>
          </div>
        </div>
      </section>
    </div>
  `,
})
export class SecretValueStories {}
