import { Component, computed, effect, inject, input, signal } from '@angular/core';

import { PageCredentialsResponse, PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton, loadOn, SECRET_MASK } from '../../shared';

/**
 * A pages-specific add-on: the `hugo deploy` target that publishes a page through the blcks S3
 * endpoint, the deploy command carrying the page's S3 secrets, and the address it is served under.
 * {@link snippet} and {@link deploySnippet} build both, so the rendered and the copied text cannot
 * drift apart.
 *
 * Each environment holds its own content and so its own bucket and secrets, so the snippet is built
 * for the environment the publish tab is set to. A staging key cannot write over production.
 *
 * The page carries no secret. The keys of that one environment are read from the credentials
 * endpoint when the hint renders, and nowhere else. The secret key is masked in the rendered command
 * until the reader shows it; the copy action always copies the real command.
 */
@Component({
  selector: 'blcks-page-hugo-deployment-hint',
  imports: [CopyButton],
  templateUrl: './page-hugo-deployment-hint.html',
  styles: `
    /* Quiet until hovered, like the copy action beside it. */
    .secret-toggle {
      border: 0;
      background: transparent;
      padding: 0;
      color: inherit;
      font: inherit;
      white-space: nowrap;
    }

    .secret-toggle:hover {
      color: var(--app-accent);
    }
  `,
})
export class PageHugoDeploymentHint {
  private readonly translations = inject(Translations);
  protected readonly t = this.translations.messages;
  private readonly pages = inject(PagesControllerService);

  readonly page = input.required<PageResponse | null>();

  /** The environment the publish tab is set to; the snippet publishes to its bucket. */
  readonly environmentId = input.required<string>();

  /** The publish tab's environment: the bucket to write to. */
  private readonly environment = computed(() =>
    this.page()?.environments.find((entry) => entry.environment.id === this.environmentId()),
  );

  /**
   * What the credentials are read for: the page and the environment, as one string. A string, so a
   * new read of the page with the same id and environment does not read the keys again.
   */
  private readonly credentialsKey = computed(() => {
    const id = this.page()?.id;
    const environmentId = this.environmentId();
    return id && environmentId ? `${id}/${environmentId}` : null;
  });

  private readonly credentials = signal<PageCredentialsResponse[]>([]);
  protected readonly credentialsLoading = signal(true);
  protected readonly credentialsError = signal(false);

  /** The keys of the publish tab's environment; the endpoint answers that environment alone. */
  private readonly environmentCredentials = computed(() =>
    this.credentials().find((entry) => entry.environment.id === this.environmentId()),
  );

  /** Whether the secret key is shown in the rendered command. Hidden again for another environment. */
  protected readonly shown = signal(false);

  protected readonly toggleLabel = computed(() => {
    const messages = this.t().common.secret;
    return this.translations.format(this.shown() ? messages.hideLabel : messages.showLabel, {
      label: this.t().pages.publish.secretKey,
    });
  });

  protected readonly bucket = computed(() => this.environment()?.['bucket'] ?? '');

  /**
   * Whether this environment has publish keys. They are minted by the first deployment into the
   * environment, together with the bucket, so an environment the page never ran in has none and
   * the deploy command cannot be built. See the pages service, which mints them before a deploy.
   */
  protected readonly hasCredentials = computed(() => {
    const credentials = this.environmentCredentials();
    return !!credentials?.accessKey && !!credentials.secretKey;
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

  /** The command that is copied: always with the real secret key. */
  protected readonly deploySnippet = computed(() => this.buildDeploySnippet(false));

  /** The command on screen: the secret key is masked until the reader shows it. */
  protected readonly renderedDeploySnippet = computed(() => this.buildDeploySnippet(!this.shown()));

  constructor() {
    loadOn(
      this.credentialsKey,
      (key) => {
        const [id, environmentId] = key.split('/');
        return this.pages.getPageCredentials(id, environmentId);
      },
      { loading: this.credentialsLoading, error: this.credentialsError, value: this.credentials },
    );

    effect(() => {
      this.environmentId();
      this.shown.set(false);
    });
  }

  protected toggleSecret(): void {
    this.shown.update((shown) => !shown);
  }

  // hugo takes the S3 credentials from the AWS environment variables
  private buildDeploySnippet(masked: boolean): string {
    const credentials = this.environmentCredentials();
    if (!credentials) {
      return '';
    }
    return [
      `AWS_ACCESS_KEY_ID=${credentials.accessKey} \\`,
      `AWS_SECRET_ACCESS_KEY=${masked ? SECRET_MASK : credentials.secretKey} \\`,
      'AWS_REGION=blcks \\',
      `hugo deploy --target ${this.target()}`,
    ].join('\n');
  }
}
