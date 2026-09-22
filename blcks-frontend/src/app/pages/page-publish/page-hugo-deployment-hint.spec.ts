import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi } from 'vitest';

import { PageHugoDeploymentHint } from './page-hugo-deployment-hint';
import { PageCredentialsResponse, PageResponse } from '../../api';

const PAGE: PageResponse = {
  id: '1',
  name: 'my-site',
  type: 'pages',
  capabilities: {
    requiresServer: false,
    supportsTakeout: true,
    supportsHealthCheck: false,
    supportsSecretRotation: false,
  },
  environmentStatus: [],
  status: 'idle',
  statusTone: 'ok',
  health: 'healthy',
  created: '2026-08-09T10:00:00Z',
  domains: [],
  environments: [
    {
      environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
      bucket: 'tenant1-default-my-site',
      endpoints: ['http://my-site.tenant1.blcks.local'],
      deployed: true,
    },
    {
      environment: { id: 'environment-2', resourceId: 'env0000000002', name: 'staging' },
      bucket: 'tenant1-staging-my-site',
      endpoints: [],
      deployed: false,
    },
  ],
  s3Endpoint: 'http://s3.blcks.local',
};

/** What the credentials endpoint answers per environment; staging was never deployed. */
const CREDENTIALS: Record<string, PageCredentialsResponse> = {
  'environment-1': {
    environment: { id: 'environment-1', resourceId: 'env0000000001', name: 'default' },
    accessKey: 'the-access-key',
    secretKey: 'the-secret-key',
  },
  'environment-2': {
    environment: { id: 'environment-2', resourceId: 'env0000000002', name: 'staging' },
    accessKey: '',
    secretKey: '',
  },
};

describe('PageHugoDeploymentHint', () => {
  let fixture: ComponentFixture<PageHugoDeploymentHint>;
  let httpTesting: HttpTestingController;
  let writeText: ReturnType<typeof vi.fn>;

  function flushCredentials(environmentId: string): void {
    const request = httpTesting.expectOne(
      (req) => req.method === 'GET' && req.url.endsWith('/services/pages/1/credentials'),
    );
    // the keys of the one environment on screen, not of every environment the page has
    expect(request.request.params.get('environment')).toBe(environmentId);
    request.flush([CREDENTIALS[environmentId]]);
    fixture.detectChanges();
  }

  function render(environmentId: string): void {
    fixture = TestBed.createComponent(PageHugoDeploymentHint);
    fixture.componentRef.setInput('page', PAGE);
    fixture.componentRef.setInput('environmentId', environmentId);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    await TestBed.configureTestingModule({
      imports: [PageHugoDeploymentHint],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
    render('environment-1');
    flushCredentials('environment-1');
  });

  afterEach(() => httpTesting.verify());

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function deploySnippet(): string {
    return element().querySelectorAll('.terminal__body pre')[1].textContent!;
  }

  function toggle(): HTMLButtonElement {
    return element().querySelector('.secret-toggle') as HTMLButtonElement;
  }

  it('renders the deployment target with the page bucket and endpoint', () => {
    const snippet = element().querySelector('.terminal__body pre')!.textContent!;

    // the first environment is offered until the reader picks another
    expect(snippet).toContain('s3://tenant1-default-my-site');
    expect(snippet).toContain('endpoint=http://s3.blcks.local');
    // one hugo.toml can hold several targets, so the name is the bucket's, not a shared one
    expect(snippet).toContain('name = "tenant1-default-my-site"');
    // the served-at address lives on the endpoints tab, not in the publish hint
    expect(element().textContent).not.toContain('Served at');
  });

  // each environment holds its own content, so the target has to say which one it publishes to.
  // The publish tab owns that choice and hands it down, see the rule about a tab's controls.
  it('publishes to the bucket of the environment the tab is set to', () => {
    fixture.componentRef.setInput('environmentId', 'environment-2');
    fixture.detectChanges();
    flushCredentials('environment-2');

    const snippet = element().querySelector('.terminal__body pre')!.textContent!;
    expect(snippet).toContain('s3://tenant1-staging-my-site');
    // the target is named after the bucket, so it follows the environment too
    expect(snippet).toContain('name = "tenant1-staging-my-site"');
  });

  it('renders no control of its own; the tab carries it', () => {
    expect(element().querySelector('blcks-environment-picker')).toBeNull();
  });

  // a screen share or a screenshot must not hand over a live write key for the bucket
  it('renders the deploy command with the secret key masked', () => {
    expect(deploySnippet()).toContain('AWS_ACCESS_KEY_ID=the-access-key');
    expect(deploySnippet()).toContain('AWS_SECRET_ACCESS_KEY=••••••••••••');
    expect(deploySnippet()).toContain('hugo deploy --target tenant1-default-my-site');
    expect(element().textContent).not.toContain('the-secret-key');
    expect(toggle().getAttribute('aria-label')).toBe('Show the secret key');
  });

  it('shows the secret key when the reader asks for it, and hides it again', () => {
    toggle().click();
    fixture.detectChanges();

    expect(deploySnippet()).toContain('AWS_SECRET_ACCESS_KEY=the-secret-key');
    expect(toggle().getAttribute('aria-label')).toBe('Hide the secret key');

    toggle().click();
    fixture.detectChanges();

    expect(deploySnippet()).not.toContain('the-secret-key');
  });

  // The keys are minted by the first deployment into the environment, so an environment the page
  // never ran in has none; a command with two empty variables would only fail on the reader.
  it('names the missing deployment instead of a command without credentials', () => {
    fixture.componentRef.setInput('environmentId', 'environment-2');
    fixture.detectChanges();
    flushCredentials('environment-2');

    expect(element().querySelectorAll('.terminal__body pre')).toHaveLength(1);
    expect(element().textContent).not.toContain('AWS_ACCESS_KEY_ID');
    expect(element().textContent).toContain('Deploy the page into this environment first');
    // the target is known without a deployment, so the hugo.toml snippet stays
    expect(element().querySelector('.terminal__body pre')!.textContent).toContain(
      's3://tenant1-staging-my-site',
    );
  });

  it('says so when the publish credentials cannot be read', () => {
    fixture.componentRef.setInput('environmentId', 'environment-2');
    fixture.detectChanges();
    httpTesting
      .expectOne((req) => req.url.endsWith('/services/pages/1/credentials'))
      .flush('boom', { status: 500, statusText: 'Internal Server Error' });
    fixture.detectChanges();

    expect(element().textContent).toContain('Could not load the publish credentials.');
    expect(element().textContent).not.toContain('AWS_ACCESS_KEY_ID');
  });

  it('copies the rendered snippet to the clipboard', async () => {
    const button = element().querySelector('.copy-button') as HTMLButtonElement;
    button.click();

    expect(writeText).toHaveBeenCalledTimes(1);
    // the copied text is the text on screen, not a second rendering of it
    expect(writeText.mock.calls[0][0]).toBe(
      element().querySelector('.terminal__body pre')!.textContent,
    );

    await Promise.resolve();
    fixture.detectChanges();
    expect(button.textContent).toContain('Copied');
  });

  // most readers want the command in the clipboard, so copying works while the key is hidden
  it('copies the deploy command with the real secret key while it is masked', () => {
    const button = element().querySelectorAll('.copy-button')[1] as HTMLButtonElement;
    button.click();

    expect(writeText).toHaveBeenCalledTimes(1);
    expect(writeText.mock.calls[0][0]).toContain('AWS_SECRET_ACCESS_KEY=the-secret-key');
  });

  it('offers to select the snippet when the clipboard api is unavailable', () => {
    Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true });

    render('environment-1');
    flushCredentials('environment-1');
    const button = element().querySelector('.copy-button') as HTMLButtonElement;

    expect(button.textContent).toContain('Select');

    button.click();

    expect(window.getSelection()?.toString()).toContain('s3://tenant1-default-my-site');
    expect(writeText).not.toHaveBeenCalled();
  });
});
