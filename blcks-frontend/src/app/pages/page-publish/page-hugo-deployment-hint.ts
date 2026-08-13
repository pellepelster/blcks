import { Component, computed, inject, input } from '@angular/core';

import { PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton } from '../../shared';

/**
 * Pages-specific add-on: the `hugo deploy` target that publishes a page through
 * the blcks S3 endpoint, the deploy command carrying the page's S3 credentials,
 * and the address it is served under. The snippets are built in {@link snippet}
 * and {@link deploySnippet} so the rendered and the copied text cannot drift apart.
 */
@Component({
  selector: 'blcks-page-hugo-deployment-hint',
  imports: [CopyButton],
  templateUrl: './page-hugo-deployment-hint.html',
})
export class PageHugoDeploymentHint {
  protected readonly t = inject(Translations).messages;

  readonly page = input.required<PageResponse | null>();

  protected readonly snippet = computed(() => {
    const page = this.page();
    if (!page) {
      return '';
    }
    return [
      '[deployment]',
      '[[deployment.targets]]',
      'name = "blcks"',
      `URL = "s3://${page.bucket}?endpoint=${page.s3Endpoint}&region=blcks&use_path_style=true"`,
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
