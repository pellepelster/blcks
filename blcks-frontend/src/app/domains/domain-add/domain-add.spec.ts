import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { DomainAdd } from './domain-add';

describe('DomainAdd', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DomainAdd],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render() {
    const fixture = TestBed.createComponent(DomainAdd);
    fixture.detectChanges();
    return fixture;
  }

  function setName(fixture: ReturnType<typeof render>, value: string): void {
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    fixture.detectChanges();
  }

  function submit(fixture: ReturnType<typeof render>): void {
    (fixture.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(
      new Event('submit'),
    );
    fixture.detectChanges();
  }

  it('does not submit a name that is not a valid domain', () => {
    const fixture = render();
    setName(fixture, 'not_a_domain');
    submit(fixture);
    httpTesting.expectNone((req) => req.method === 'POST');
    expect(fixture.nativeElement.textContent).toContain("Must be a domain name like 'example.com'");
  });

  it('posts the canonical lowercase domain and navigates to its view', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    setName(fixture, ' Example.COM ');
    submit(fixture);

    const request = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/domains'),
    );
    expect(request.request.body).toEqual({ name: 'example.com' });
    request.flush({ id: '1', name: 'example.com', created: '2026-08-09T10:00:00Z' });
    expect(navigate).toHaveBeenCalledWith(['/domains', '1']);
  });

  it('shows the server validation error when the domain is already registered', () => {
    const fixture = render();
    setName(fixture, 'example.com');
    submit(fixture);

    httpTesting
      .expectOne((req) => req.method === 'POST' && req.url.endsWith('/domains'))
      .flush(
        {
          errors: [
            { code: 'NAME_TAKEN', field: 'name', message: 'this domain is already registered' },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('this domain is already registered');
  });

  // The page renders the name alone, so an error against any other field has no control to
  // appear under and would be lost - a refused create then looks like nothing happened.
  it('shows an error naming a field the page does not render', () => {
    const fixture = render();
    setName(fixture, 'example.com');
    submit(fixture);

    httpTesting
      .expectOne((req) => req.method === 'POST' && req.url.endsWith('/domains'))
      .flush(
        {
          errors: [{ code: 'AT_LIMIT', field: 'tenant', message: 'no more domains can be added' }],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.alert-danger')?.textContent).toContain(
      'no more domains can be added',
    );
  });
});
