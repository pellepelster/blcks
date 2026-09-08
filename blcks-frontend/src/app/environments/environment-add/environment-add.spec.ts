import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { EnvironmentAdd } from './environment-add';

describe('EnvironmentAdd', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [EnvironmentAdd],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render() {
    const fixture = TestBed.createComponent(EnvironmentAdd);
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

  it('does not submit a name the backend would reject', () => {
    const fixture = render();
    setName(fixture, '1_staging');
    submit(fixture);
    httpTesting.expectNone((req) => req.method === 'POST');
    expect(fixture.nativeElement.textContent).toContain('Must start with a letter');
  });

  it('posts the canonical lowercase name and opens the environment it made', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    setName(fixture, ' Staging ');
    submit(fixture);

    const request = httpTesting.expectOne(
      (req) => req.method === 'POST' && req.url.endsWith('/environments'),
    );
    expect(request.request.body).toEqual({ name: 'staging' });
    request.flush({ id: '1', resourceId: 'r1', name: 'staging', publicDefault: false });
    expect(navigate).toHaveBeenCalledWith(['/environments', '1']);
  });

  // the tenant's limit is only known to the backend, so a full tenant walks into the form and
  // learns it here; the error names no field, so it belongs above the form, not under the name
  it('shows the refused create above the form when the limit is reached', () => {
    const fixture = render();
    setName(fixture, 'staging');
    submit(fixture);

    httpTesting
      .expectOne((req) => req.method === 'POST' && req.url.endsWith('/environments'))
      .flush(
        {
          errors: [
            {
              code: 'LIMIT_REACHED',
              field: '',
              message:
                'an organization can have at most 3 environments, delete one before you add another',
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    const alert = fixture.nativeElement.querySelector('.alert-danger') as HTMLElement | null;
    expect(alert?.textContent).toContain(
      'an organization can have at most 3 environments, delete one before you add another',
    );
  });
});
