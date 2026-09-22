import { Component } from '@angular/core';
import { of } from 'rxjs';

import { PageCredentialsResponse, PageResponse, PagesControllerService } from '../api';
import { PageHugoDeploymentHint } from '../pages/page-publish/page-hugo-deployment-hint';

/** The publish keys per environment; staging was never deployed, so it has none yet. */
const CREDENTIALS: PageCredentialsResponse[] = [
  {
    environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
    accessKey: 'blog-access-key',
    secretKey: 'blog-secret-key',
  },
  {
    environment: { id: 'environment-2', resourceId: 'env0000000002', name: 'staging' },
    accessKey: '',
    secretKey: '',
  },
];

/** Stands in for the backend: the credentials endpoint, which answers the one environment asked for. */
class StubPages {
  getPageCredentials(_id: string, environment?: string) {
    return of(CREDENTIALS.filter((entry) => entry.environment.id === environment));
  }
}

/** Visual story for the publish snippet panel, exercised by the Playwright spec. */
@Component({
  selector: 'blcks-publish-stories',
  imports: [PageHugoDeploymentHint],
  providers: [{ provide: PagesControllerService, useClass: StubPages }],
  template: `
    <div class="container py-4" style="max-width: 48rem">
      <section data-story="publish">
        <!-- the publish tab owns the environment control and hands the choice down -->
        <blcks-page-hugo-deployment-hint [page]="page" [environmentId]="environmentId" />
      </section>

      <!-- the same panel for an environment the page never ran in, which therefore has no keys -->
      <section data-story="publish-not-deployed" class="mt-4">
        <blcks-page-hugo-deployment-hint [page]="page" [environmentId]="notDeployedEnvironmentId" />
      </section>
    </div>
  `,
})
export class PublishStories {
  protected readonly environmentId = 'environment-1';
  protected readonly notDeployedEnvironmentId = 'environment-2';

  protected readonly page: PageResponse = {
    id: '1',
    name: 'blog',
    type: 'pages',
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    capabilities: {
      requiresServer: false,
      supportsTakeout: true,
      supportsHealthCheck: false,
      supportsSecretRotation: false,
    },
    environmentStatus: [],
    domains: [],
    environments: [
      {
        environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
        bucket: 'tenant1-default-blog',
        // the page's own host serves the tenant's default environment and no other
        endpoints: ['http://blog.tenant1.blcks.local'],
        deployed: true,
      },
      {
        environment: { id: 'environment-2', resourceId: 'env0000000002', name: 'staging' },
        bucket: 'tenant1-staging-blog',
        endpoints: [],
        deployed: false,
      },
    ],
    s3Endpoint: 'http://s3.blcks.local',
  };
}
