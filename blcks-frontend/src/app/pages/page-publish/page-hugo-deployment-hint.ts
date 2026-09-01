import { Component, computed, inject, input } from '@angular/core';

import { PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton } from '../../shared';

/**
 * Pages-specific add-on: the `hugo deploy` target that publishes a page through
 * the blcks S3 endpoint, the deploy command carrying the page's S3 credentials,
 * and the address it is served under. The snippets are built in {@link snippet}
 * and {@link deploySnippet} so the rendered and the copied text cannot drift apart.
 *
 * Each environment holds its own content and so has its own bucket, so the snippet is built for
 * the environment the publish tab is set to - the tab owns that control, see the rule about a
 * tab's controls in doc/architecture/FRONTEND.md. The credentials are the page's own and are the
 * same for every environment.
 */
@Component({
  selector: 'blcks-page-hugo-deployment-hint',
  imports: [CopyButton],
  templateUrl: './page-hugo-deployment-hint.html',
})
export class PageHugoDeploymentHint {
  protected readonly t = inject(Translations).messages;

  readonly page = input.required<PageResponse | null>();

  /** The environment the publish tab is set to; the snippet publishes to its bucket. */
  readonly environmentId = input.required<string>();

  protected readonly bucket = computed(
    () =>
      this.page()?.environments.find((entry) => entry.environment.id === this.environmentId())
        ?.bucket ?? '',
  );

  protected readonly snippet = computed(() => {
    const page = this.page();
    if (!page) {
      return '';
    }
    return [
      '[deployment]',
      '[[deployment.targets]]',
      'name = "blcks"',
      `URL = "s3://${this.bucket()}?endpoint=${page.s3Endpoint}&region=blcks&use_path_style=true"`,
    ].join('\n');
  });

  // hugo takes the S3 credentials from the AWS environment variables
  protected readonly deploySnippet = computed(() => {
    const page = this.page();
    if (!page) {
      return '';
    }
    return [
      `AWS_ACCESS_KEY_ID=${page.accessKey} \\`,
      `AWS_SECRET_ACCESS_KEY=${page.secretKey} \\`,
      'AWS_REGION=blcks \\',
      'hugo deploy --target blcks',
    ].join('\n');
  });
}
