import { Component, computed, effect, inject, input, signal } from '@angular/core';

import { PageCredentialsResponse, PageResponse, PagesControllerService } from '../../api';
import { Translations } from '../../i18n';
import { CopyButton, loadOn, SECRET_MASK } from '../../shared';

@Component({
  selector: 'blcks-page-hugo-deployment-hint',
  imports: [CopyButton],
  templateUrl: './page-hugo-deployment-hint.html',
  styles: `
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

  readonly environmentId = input.required<string>();

  private readonly environment = computed(() =>
    this.page()?.environments.find((entry) => entry.environment.id === this.environmentId()),
  );

  private readonly credentialsKey = computed(() => {
    const id = this.page()?.id;
    const environmentId = this.environmentId();
    return id && environmentId ? `${id}/${environmentId}` : null;
  });

  private readonly credentials = signal<PageCredentialsResponse[]>([]);
  protected readonly credentialsLoading = signal(true);
  protected readonly credentialsError = signal(false);

  private readonly environmentCredentials = computed(() =>
    this.credentials().find((entry) => entry.environment.id === this.environmentId()),
  );

  protected readonly shown = signal(false);

  protected readonly toggleLabel = computed(() => {
    const messages = this.t().common.secret;
    return this.translations.format(this.shown() ? messages.hideLabel : messages.showLabel, {
      label: this.t().pages.publish.secretKey,
    });
  });

  protected readonly bucket = computed(() => this.environment()?.['bucket'] ?? '');

  protected readonly hasCredentials = computed(() => {
    const credentials = this.environmentCredentials();
    return !!credentials?.accessKey && !!credentials.secretKey;
  });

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

  protected readonly deploySnippet = computed(() => this.buildDeploySnippet(false));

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
