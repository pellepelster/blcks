import { Component, computed, inject, input } from '@angular/core';

import { PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton } from '../../shared';

/**
 * A pages-specific add-on: the `hugo deploy` target that publishes a page through the blcks S3
 * endpoint, the deploy command carrying the page's S3 secrets, and the address it is served under.
 * {@link snippet} and {@link deploySnippet} build both, so the rendered and the copied text cannot
 * drift apart.
 *
 * Each environment holds its own content and so its own bucket and secrets, so the snippet is built
 * for the environment the publish tab is set to. A staging key cannot write over production.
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

  /** The publish tab's environment: the bucket to write to, and the keys that may write to it. */
  private readonly environment = computed(() =>
    this.page()?.environments.find((entry) => entry.environment.id === this.environmentId()),
  );

  protected readonly bucket = computed(() => this.environment()?.['bucket'] ?? '');

  /**
   * Whether this environment has publish keys. They are minted by the first deployment into the
   * environment, together with the bucket, so an environment the page never ran in has none and
   * the deploy command cannot be built. See the pages service, which mints them before a deploy.
   */
  protected readonly hasCredentials = computed(() => {
    const environment = this.environment();
    return !!environment?.['accessKey'] && !!environment['secretKey'];
  });

  /**
   * What the target is called in hugo.toml and on the deploy command line.
   *
   * The bucket name, which is `<tenant>-<environment>-<page>`: a hugo.toml holds every target a
   * site publishes to, so one shared name would collide the moment a second blcks page - or the
   * same page in a second environment - was added to it.
   */
  protected readonly target = computed(() => this.bucket());

  protected readonly snippet = computed(() => {
    const page = this.page();
    if (!page) {
      return '';
    }
    return [
      '[deployment]',
      '[[deployment.targets]]',
      `name = "${this.target()}"`,
      `URL = "s3://${this.bucket()}?endpoint=${page.s3Endpoint}&region=blcks&use_path_style=true"`,
    ].join('\n');
  });

  // hugo takes the S3 credentials from the AWS environment variables
  protected readonly deploySnippet = computed(() => {
    const environment = this.environment();
    if (!environment) {
      return '';
    }
    return [
      `AWS_ACCESS_KEY_ID=${environment['accessKey']} \\`,
      `AWS_SECRET_ACCESS_KEY=${environment['secretKey']} \\`,
      'AWS_REGION=blcks \\',
      `hugo deploy --target ${this.target()}`,
    ].join('\n');
  });
}
