import { Component, input } from '@angular/core';

/**
 * Pages-specific editor add-on: shows the hugo deploy target for publishing the
 * page against the blcks S3 endpoint. First example of a custom component hosted
 * by the {@link PageEditor} slots.
 */
@Component({
  selector: 'app-page-deployment-hint',
  template: `
    @if (name()) {
      <div class="card mt-3">
        <div class="card-header label-mono">Publish</div>
        <div class="card-body">
          <p class="text-muted mb-2">
            Publish this page with <span class="font-mono">hugo deploy</span> using the blcks S3
            endpoint (<span class="font-mono">&lt;backend&gt;/s3</span>) as deployment target:
          </p>
          <pre class="font-mono mb-0">
[deployment]
[[deployment.targets]]
name = "blcks"
URL = "s3://{{ name() }}?endpoint=&lt;backend&gt;/s3&region=local&use_path_style=true"</pre>
        </div>
      </div>
    }
  `,
})
export class PageDeploymentHint {
  readonly name = input.required<string>();
}
