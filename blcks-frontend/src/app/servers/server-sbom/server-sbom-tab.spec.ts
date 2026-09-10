import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi } from 'vitest';

import { ServerSbomTab } from './server-sbom-tab';
import { ServerSbomPackageResponse } from '../../api';
import { Translations } from '../../i18n';

/** The search box, the paging, and what an empty answer says depending on why it is empty. */
describe('ServerSbomTab', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    vi.useFakeTimers();
    await TestBed.configureTestingModule({
      imports: [ServerSbomTab],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'srv1' }), data: {} } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  function pkg(overrides: Partial<ServerSbomPackageResponse> = {}): ServerSbomPackageResponse {
    return {
      id: 'srv1:pkg-1',
      server: { id: 'srv1', resourceId: 'abc123', name: 'web-1' },
      reportCreated: '2026-09-04T02:00:00Z',
      name: 'openssl',
      version: '3.5.4-1',
      kind: 'LIBRARY',
      purl: 'pkg:deb/debian/openssl@3.5.4-1',
      licenses: ['Apache-2.0'],
      supplier: 'Debian',
      description: 'Secure Sockets Layer toolkit',
      homepage: 'https://www.openssl.org',
      ...overrides,
    };
  }

  function create() {
    const fixture = TestBed.createComponent(ServerSbomTab);
    fixture.detectChanges();
    return fixture;
  }

  /** The one read of a page, whatever query it carried. */
  function answer(items: ServerSbomPackageResponse[], total = items.length, pageSize = 25) {
    const request = httpTesting.expectOne((req) => req.url.includes('/sbom'));
    request.flush({ items, total, page: 0, pageSize });
    return request.request;
  }

  it('reads the packages of the server the route names', () => {
    const fixture = create();

    const request = answer([pkg()]);

    // the server is a path segment now, the way everything else that belongs to one entity is
    expect(request.urlWithParams).toContain('/servers/srv1/sbom');
    expect(request.params.get('pageSize')).toBe('25');
    expect(request.params.get('search')).toBeNull();

    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('openssl');
    expect(el.textContent).toContain('3.5.4-1');
    // the table shows the package and its version; what else the endpoint answers is not a column
    expect(el.textContent).not.toContain('pkg:deb/debian/openssl@3.5.4-1');
    expect(el.textContent).not.toContain('Apache-2.0');
  });

  it('sends what was typed once the typing settles, and asks for the first page again', () => {
    const fixture = create();
    answer([pkg()], 400);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const box = el.querySelector('input[type="search"]') as HTMLInputElement;
    box.value = 'ssl';
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    // still nothing on the wire: the debounce has not run out
    httpTesting.expectNone((req) => req.url.includes('/sbom'));

    vi.advanceTimersByTime(300);
    fixture.detectChanges();

    expect(answer([pkg()]).params.get('search')).toBe('ssl');
  });

  it('asks for the page the paginator was clicked to', async () => {
    const fixture = create();
    answer([pkg()], 100);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const next = Array.from(el.querySelectorAll<HTMLButtonElement>('.page-link')).find(
      (button) => button.textContent?.trim() === '2',
    );
    next?.click();
    fixture.detectChanges();

    expect(answer([pkg()], 100).params.get('page')).toBe('1');
  });

  it('says the machine reported nothing when nothing was searched for', () => {
    const fixture = create();
    answer([]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'The machine has not reported a scan so far',
    );
  });

  it('says the search found nothing when a search is in force', () => {
    const fixture = create();
    answer([pkg()]);
    fixture.detectChanges();

    const box = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type="search"]',
    ) as HTMLInputElement;
    box.value = 'nothing-like-this';
    box.dispatchEvent(new Event('input'));
    vi.advanceTimersByTime(300);
    fixture.detectChanges();

    answer([]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No package matches your search',
    );
  });

  it('says when the scan behind the page was made', () => {
    const fixture = create();
    answer([pkg()]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Scanned');
  });

  it('translates the tab', () => {
    const fixture = create();
    answer([pkg()]);
    TestBed.inject(Translations).setLocale('de');
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    // the placeholder is an attribute, the column heads are text: both follow the locale
    expect(el.querySelector('input[type="search"]')?.getAttribute('placeholder')).toBe(
      'Pakete durchsuchen',
    );
    expect(el.textContent).toContain('Paket');
  });
});
