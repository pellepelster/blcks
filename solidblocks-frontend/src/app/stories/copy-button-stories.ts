import { Component } from '@angular/core';

import { CopyButton } from '../shared';

/** Visual story for the shared copy button, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-copy-button-stories',
  imports: [CopyButton],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="copy-button">
        <p class="mb-3">
          <span class="font-mono fw-semibold" #value>192.0.2.1</span>
          <blcks-copy-button
            class="ms-2"
            [text]="'192.0.2.1'"
            [selectTarget]="value"
            label="the A record value"
          />
        </p>

        <div class="terminal">
          <div class="terminal__bar">
            <span class="dot dot--g"></span>
            <span class="dot dot--y"></span>
            <span class="dot dot--a"></span>
            <span>terminal context</span>
            <blcks-copy-button
              class="ms-auto"
              [text]="'echo hello'"
              [selectTarget]="command"
              label="the command"
            />
          </div>
          <div class="terminal__body">
            <pre class="mb-0" #command>echo hello</pre>
          </div>
        </div>
      </section>
    </div>
  `,
})
export class CopyButtonStories {}
