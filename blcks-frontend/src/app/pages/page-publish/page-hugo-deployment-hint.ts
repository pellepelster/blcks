import { Component, computed, inject, input, signal } from '@angular/core';

import { PageResponse } from '../../api';
import { Translations } from '../../i18n';
import { EnvironmentPicker } from '../../services/environment-picker/environment-picker';
import { CopyButton } from '../../shared';

/**
 * Pages-specific add-on: the `hugo deploy` target that publishes a page through
 * the blcks S3 endpoint, the deploy command carrying the page's S3 credentials,
 * and the address it is served under. The snippets are built in {@link snippet}
 * and {@link deploySnippet} so the rendered and the copied text cannot drift apart.
 *
 * Each environment holds its own content and so has its own bucket; the picker chooses
 * which one the snippet publishes to. The credentials are the page's own and are the
 * same for all of them.
 */
@Component({
  selector: 'blcks-page-hugo-deployment-hint',
  imports: [CopyButton, EnvironmentPicker],
  templateUrl: './page-hugo-deployment-hint.html',
})
export class PageHugoDeploymentHint {
  protected readonly t = inject(Translations).messages;

  readonly page = input.required<PageResponse | null>();

  /** The environment the reader picked, or none while the default one still applies. */
  private readonly picked = signal<string | null>(null);

  protected readonly choices = computed(() =>
    (this.page()?.environments ?? []).map((entry) => ({
      environmentId: entry.environment.id,
      environmentName: entry.environment.name ?? entry.environment.id,
    })),
  );

  protected readonly selected = computed(
    () => this.picked() ?? this.choices()[0]?.environmentId ?? '',
  );

  protected readonly bucket = computed(
    () =>
      this.page()?.environments.find((entry) => entry.environment.id === this.selected())?.bucket ??
      '',
  );

  protected select(environmentId: string): void {
    this.picked.set(environmentId);
  }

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
