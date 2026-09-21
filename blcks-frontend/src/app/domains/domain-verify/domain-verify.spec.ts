import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi } from 'vitest';

import { DomainVerify } from './domain-verify';

describe('DomainVerify', () => {
  let httpTesting: HttpTestingController;
  let writeText: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
    });

    await TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }) } },
        },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function createAndFlush(): ComponentFixture<DomainVerify> {
    const fixture = TestBed.createComponent(DomainVerify);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains/1/verify'))
      .flush({
        entries: [
          { type: 'A', expectedValue: '192.0.2.1', health: 'OK', actualValues: ['192.0.2.1'] },
          {
            type: 'A',
            expectedValue: '192.0.2.2',
            health: 'MISMATCH',
            actualValues: ['203.0.113.7'],
          },
          { type: 'AAAA', expectedValue: '2001:db8::1', health: 'MISSING', actualValues: [] },
        ],
      });
    fixture.detectChanges();
    return fixture;
  }

  it('renders one row per DNS entry with type, expected value, found values and state', () => {
    const el = createAndFlush().nativeElement as HTMLElement;

    const rows = el.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(3);
    expect(rows[0].textContent).toContain('A');
    expect(rows[0].textContent).toContain('192.0.2.1');
    expect(rows[0].querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(rows[1].textContent).toContain('192.0.2.2');
    expect(rows[1].textContent).toContain('203.0.113.7');
    expect(rows[1].querySelector('.status-text-failed')?.textContent).toContain('mismatch');
    expect(rows[2].textContent).toContain('AAAA');
    expect(rows[2].textContent).toContain('2001:db8::1');
    // a domain that does not resolve has no found values
    expect(rows[2].children[2].textContent?.trim()).toBe('-');
    expect(rows[2].querySelector('.status-text-failed')?.textContent).toContain('missing');
    expect(el.querySelectorAll('.copy-button')).toHaveLength(3);
  });

  it('copies the expected value of a row', () => {
    const el = createAndFlush().nativeElement as HTMLElement;

    (el.querySelector('.copy-button') as HTMLButtonElement).click();

    expect(writeText).toHaveBeenCalledWith('192.0.2.1');
  });

  it('shows an error state when the request fails', () => {
    const fixture = TestBed.createComponent(DomainVerify);
    httpTesting
      .expectOne((req) => req.url.endsWith('/domains/1/verify'))
      .flush('nope', { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Could not load the verification state.',
    );
  });
});
