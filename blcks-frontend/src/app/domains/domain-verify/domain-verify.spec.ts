import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { vi } from 'vitest';

import { DomainVerify } from './domain-verify';
import { DnsEntryResponse, DomainVerifyResponse } from '../../api';

describe('DomainVerify', () => {
  let httpTesting: HttpTestingController;
  let writeText: ReturnType<typeof vi.fn>;

  const txt: DnsEntryResponse = {
    type: 'TXT',
    name: '_blcks-verification.example.com',
    expectedValue: 'blcks-verification=0123',
    health: 'MISSING',
    actualValues: [],
  };

  const pending: DomainVerifyResponse = {
    entries: [
      txt,
      {
        type: 'A',
        name: 'example.com',
        expectedValue: '192.0.2.1',
        health: 'OK',
        actualValues: ['192.0.2.1'],
      },
      {
        type: 'A',
        name: 'example.com',
        expectedValue: '192.0.2.2',
        health: 'MISMATCH',
        actualValues: ['203.0.113.7'],
      },
      {
        type: 'AAAA',
        name: 'example.com',
        expectedValue: '2001:db8::1',
        health: 'MISSING',
        actualValues: [],
      },
    ],
  };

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

  function createAndFlush(
    response: DomainVerifyResponse = pending,
  ): ComponentFixture<DomainVerify> {
    const fixture = TestBed.createComponent(DomainVerify);
    httpTesting
      .expectOne((req) => req.method === 'GET' && req.url.endsWith('/domains/1/verify'))
      .flush(response);
    fixture.detectChanges();
    return fixture;
  }

  it('renders one row per DNS entry with type, name, expected value, found values and state', () => {
    const el = createAndFlush().nativeElement as HTMLElement;

    const rows = el.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(4);
    // the proof comes first
    expect(rows[0].textContent).toContain('TXT');
    expect(rows[0].textContent).toContain('_blcks-verification.example.com');
    expect(rows[0].textContent).toContain('blcks-verification=0123');
    expect(rows[1].textContent).toContain('A');
    expect(rows[1].textContent).toContain('192.0.2.1');
    expect(rows[1].querySelector('.status-text-running')?.textContent).toContain('ok');
    expect(rows[2].textContent).toContain('192.0.2.2');
    expect(rows[2].textContent).toContain('203.0.113.7');
    expect(rows[2].querySelector('.status-text-failed')?.textContent).toContain('mismatch');
    expect(rows[3].textContent).toContain('AAAA');
    expect(rows[3].textContent).toContain('2001:db8::1');
    // a domain that does not resolve has no found values
    expect(rows[3].children[3].textContent?.trim()).toBe('-');
    expect(rows[3].querySelector('.status-text-failed')?.textContent).toContain('missing');
    expect(el.querySelectorAll('.copy-button')).toHaveLength(4);
  });

  it('shows a pending domain with the verify action', () => {
    const el = createAndFlush().nativeElement as HTMLElement;

    expect(el.querySelector('.verification-state')?.textContent).toContain('Pending');
    expect(el.querySelector('.verify-button')?.textContent).toContain('Verify now');
  });

  it('shows a verified domain without the action', () => {
    const el = createAndFlush({ ...pending, verified: '2026-08-09T10:00:00Z' })
      .nativeElement as HTMLElement;

    expect(el.querySelector('.verification-state')?.textContent).toContain('Verified');
    expect(el.querySelector('.verify-button')).toBeNull();
  });

  it('verifies the domain and shows the answer', () => {
    const fixture = createAndFlush();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.verify-button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.verify-button')?.textContent).toContain('Verifying...');

    httpTesting
      .expectOne((req) => req.method === 'POST' && req.url.endsWith('/domains/1/verify'))
      .flush({
        ...pending,
        verified: '2026-08-09T10:00:00Z',
        entries: [
          { ...txt, health: 'OK', actualValues: [txt.expectedValue] },
          ...pending.entries.slice(1),
        ],
      });
    fixture.detectChanges();

    expect(el.querySelector('.verification-state')?.textContent).toContain('Verified');
    expect(el.querySelector('.verify-button')).toBeNull();
    expect(
      el.querySelectorAll('tbody tr')[0].querySelector('.status-text-running')?.textContent,
    ).toContain('ok');
  });

  it('shows the refusal when another account holds the domain', () => {
    const fixture = createAndFlush();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.verify-button') as HTMLButtonElement).click();
    httpTesting
      .expectOne((req) => req.method === 'POST' && req.url.endsWith('/domains/1/verify'))
      .flush(
        {
          message: 'validation failed',
          errors: [
            {
              code: 'NAME_TAKEN',
              field: 'name',
              message: 'this domain is verified for another account',
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(el.textContent).toContain('this domain is verified for another account');
    expect(el.querySelector('.verification-state')?.textContent).toContain('Pending');
  });

  it('copies the expected value of a row', () => {
    const el = createAndFlush().nativeElement as HTMLElement;

    (el.querySelector('.copy-button') as HTMLButtonElement).click();

    expect(writeText).toHaveBeenCalledWith('blcks-verification=0123');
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
