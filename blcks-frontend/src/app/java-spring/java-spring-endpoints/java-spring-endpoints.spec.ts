import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { JavaSpringEndpoints } from './java-spring-endpoints';
import { JavaSpringEndpointResponse, JavaSpringResponse } from '../../api';

function service(endpoints: JavaSpringEndpointResponse[]): JavaSpringResponse {
  return {
    id: '1',
    name: 'checkout',
    type: 'java-spring',
    status: 'idle',
    statusTone: 'ok',
    health: 'healthy',
    created: '2026-08-09T10:00:00Z',
    ports: [{ port: 8080, protocol: 'http', public: true }],
    structuredLogging: false,
    metrics: '',
    environment: {},
    links: [],
    environmentStatus: [],
    capabilities: {
      requiresServer: true,
      supportsTakeout: false,
      supportsHealthCheck: true,
      supportsSecretRotation: false,
    },
    endpoints,
  } as JavaSpringResponse;
}

@Component({
  imports: [JavaSpringEndpoints],
  template: `<blcks-java-spring-endpoints [service]="service()" [environment]="environment()" />`,
})
class Host {
  readonly service = signal<JavaSpringResponse | null>(null);
  readonly environment = signal<string | null>(null);
}

describe('JavaSpringEndpoints', () => {
  async function render(
    endpoints: JavaSpringEndpointResponse[],
    environment: string | null = null,
  ): Promise<HTMLElement> {
    await TestBed.configureTestingModule({ imports: [Host] }).compileComponents();
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.service.set(service(endpoints));
    fixture.componentInstance.environment.set(environment);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const production: JavaSpringEndpointResponse = {
    environmentId: 'env-2',
    environmentName: 'production',
    deployment: 'dep-2',
    url: 'https://checkout.production.acme.blcks.de',
  };

  /** What a rollout at a provider that hosts dns is reached at. */
  it('shows the name a service with a domain is served under', async () => {
    const el = await render([production]);

    const link = el.querySelector('a') as HTMLAnchorElement;
    expect(link.textContent?.trim()).toBe('https://checkout.production.acme.blcks.de');
    expect(link.getAttribute('href')).toBe('https://checkout.production.acme.blcks.de');
    expect(el.textContent).toContain('production');
  });

  /** A libvirt domain has no public name, so the machine's own address is what is shown. */
  it('shows the machine address and port where there is no domain', async () => {
    const el = await render([
      {
        environmentId: 'env-1',
        environmentName: 'default',
        deployment: 'dep-1',
        url: 'http://10.0.0.5:8080',
      },
    ]);

    expect((el.querySelector('a') as HTMLAnchorElement).textContent?.trim()).toBe(
      'http://10.0.0.5:8080',
    );
  });

  /** No public port, or a machine that has not reported an address yet. */
  it('says so for a rollout that has no address', async () => {
    // the generated client leaves a null url out rather than sending it
    const el = await render([
      { environmentId: 'env-1', environmentName: 'default', deployment: 'dep-1' },
    ]);

    expect(el.querySelector('a')).toBeNull();
    expect(el.textContent).toContain('No address yet');
  });

  it('says so when the service is deployed nowhere', async () => {
    const el = await render([]);

    expect(el.textContent).toContain('Not deployed anywhere yet');
  });

  /**
   * A deployment's own page is about one rollout, so the host names the environment and the tab
   * shows that one alone rather than every environment the service runs in.
   */
  it('shows only the environment its host named', async () => {
    const el = await render(
      [
        {
          environmentId: 'env-1',
          environmentName: 'default',
          deployment: 'dep-1',
          url: 'http://10.0.0.5:8080',
        },
        production,
      ],
      'env-2',
    );

    expect(el.querySelectorAll('a')).toHaveLength(1);
    expect(el.textContent).toContain('production');
    expect(el.textContent).not.toContain('default');
    // the host chose, so there is nothing to offer
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
  });

  /** A url reaches one environment, so the tab shows one and the picker says which. */
  it('shows one environment at a time where the reader picks', async () => {
    const el = await render([
      {
        environmentId: 'env-1',
        environmentName: 'default',
        deployment: 'dep-1',
        url: 'http://10.0.0.5:8080',
      },
      production,
    ]);

    const options = Array.from(el.querySelectorAll('blcks-environment-picker option'));
    expect(options.map((option) => option.textContent?.trim())).toEqual(['default', 'production']);
    expect(el.querySelectorAll('a')).toHaveLength(1);
    expect(el.querySelector('a')?.getAttribute('href')).toBe('http://10.0.0.5:8080');
  });
});
