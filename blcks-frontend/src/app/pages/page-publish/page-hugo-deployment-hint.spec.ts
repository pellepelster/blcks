import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { PageHugoDeploymentHint } from './page-hugo-deployment-hint';
import { PageResponse } from '../../api';

const PAGE: PageResponse = {
  id: '1',
  name: 'my-site',
  type: 'pages',
  status: 'ok',
  statusTone: 'ok',
  health: 'healthy',
  created: '2026-08-09T10:00:00Z',
  domains: [],
  bucket: 'tenant1-my-site',
  s3Endpoint: 'http://s3.blcks.local',
  accessKey: 'the-access-key',
  secretKey: 'the-secret-key',
  endpoints: ['http://my-site.tenant1.blcks.local'],
};

describe('PageHugoDeploymentHint', () => {
  let fixture: ComponentFixture<PageHugoDeploymentHint>;
  let writeText: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    await TestBed.configureTestingModule({ imports: [PageHugoDeploymentHint] }).compileComponents();
    fixture = TestBed.createComponent(PageHugoDeploymentHint);
    fixture.componentRef.setInput('page', PAGE);
    fixture.detectChanges();
  });

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the deployment target with the page bucket and endpoint', () => {
    const snippet = element().querySelector('.terminal__body pre')!.textContent!;

    expect(snippet).toContain('s3://tenant1-my-site');
    expect(snippet).toContain('endpoint=http://s3.blcks.local');
    // the served-at address lives on the endpoints tab, not in the publish hint
    expect(element().textContent).not.toContain('Served at');
  });

  it('renders the deploy command with the page credentials', () => {
    const snippets = element().querySelectorAll('.terminal__body pre');
    const deploySnippet = snippets[1].textContent!;

    expect(deploySnippet).toContain('AWS_ACCESS_KEY_ID=the-access-key');
    expect(deploySnippet).toContain('AWS_SECRET_ACCESS_KEY=the-secret-key');
    expect(deploySnippet).toContain('hugo deploy --target blcks');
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

  it('offers to select the snippet when the clipboard api is unavailable', () => {
    Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true });

    const rerendered = TestBed.createComponent(PageHugoDeploymentHint);
    rerendered.componentRef.setInput('page', PAGE);
    rerendered.detectChanges();
    const el = rerendered.nativeElement as HTMLElement;
    const button = el.querySelector('.copy-button') as HTMLButtonElement;

    expect(button.textContent).toContain('Select');

    button.click();

    expect(window.getSelection()?.toString()).toContain('s3://tenant1-my-site');
    expect(writeText).not.toHaveBeenCalled();
  });
});
