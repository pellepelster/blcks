import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DomainResponse } from '../../api';
import { DomainDelete } from './domain-delete';

describe('DomainDelete', () => {
  let httpTesting: HttpTestingController;

  const domain = {
    id: 'domain-1',
    name: 'example.com',
    created: '2026-08-09T10:00:00Z',
  } as DomainResponse;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DomainDelete],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render() {
    const fixture = TestBed.createComponent(DomainDelete);
    fixture.componentRef.setInput('domain', domain);
    fixture.detectChanges();
    return fixture;
  }

  // the trigger reads 'Delete...' and the modal's confirmation 'Delete', so the match is exact
  function click(fixture: ReturnType<typeof render>, label: string): void {
    const button = [...fixture.nativeElement.querySelectorAll('button')].find(
      (candidate: HTMLButtonElement) => candidate.textContent?.trim() === label,
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();
  }

  it('asks before it deletes anything', () => {
    const fixture = render();

    httpTesting.expectNone((req) => req.method === 'DELETE');

    click(fixture, 'Delete...');
    expect(fixture.nativeElement.textContent).toContain(
      'This removes the domain from your account',
    );
    // the domain stays the customer's, so the dialog says nothing about the name becoming free
    expect(fixture.nativeElement.textContent).not.toContain('becomes free');
    httpTesting.expectNone((req) => req.method === 'DELETE');
  });

  it('deletes the domain on confirmation and lands on the list', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    click(fixture, 'Delete...');
    click(fixture, 'Delete');

    const request = httpTesting.expectOne(
      (req) => req.method === 'DELETE' && req.url.endsWith('/domains/domain-1'),
    );
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(navigate).toHaveBeenCalledWith(['/domains']);
  });

  it('shows which service blocks the delete', () => {
    const fixture = render();

    click(fixture, 'Delete...');
    click(fixture, 'Delete');

    httpTesting
      .expectOne((req) => req.method === 'DELETE')
      .flush(
        {
          errors: [
            {
              code: 'DOMAIN_IN_USE',
              field: '',
              message:
                "domain 'example.com' cannot be deleted because service 'shop' serves it in environment 'prod'",
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain("service 'shop'");
    expect(fixture.nativeElement.textContent).toContain("environment 'prod'");
  });
});
