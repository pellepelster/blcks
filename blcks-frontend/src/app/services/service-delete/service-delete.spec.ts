import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ServiceDelete } from './service-delete';

describe('ServiceDelete', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ServiceDelete],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render() {
    const fixture = TestBed.createComponent(ServiceDelete);
    fixture.componentRef.setInput('serviceId', 'service-1');
    fixture.componentRef.setInput('serviceName', 'shop');
    fixture.componentRef.setInput('serviceType', 'pages');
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

    click(fixture, 'Delete...');
    expect(fixture.nativeElement.textContent).toContain('Delete shop');
    httpTesting.expectNone((req) => req.method === 'DELETE');
  });

  it('deletes the service on confirmation and lands on the list', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    click(fixture, 'Delete...');
    click(fixture, 'Delete');

    httpTesting
      .expectOne((req) => req.method === 'DELETE' && req.url.endsWith('/services/service-1'))
      .flush(null, { status: 204, statusText: 'No Content' });

    // the list of the type it was, which is the page the reader came from
    expect(navigate).toHaveBeenCalledWith(['/services', 'pages']);
  });

  it('shows why the delete is refused and stays open', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    click(fixture, 'Delete...');
    click(fixture, 'Delete');

    httpTesting
      .expectOne((req) => req.method === 'DELETE')
      .flush(
        {
          errors: [
            {
              code: 'SERVER_DELETING',
              field: '',
              message:
                "service 'shop' cannot be deleted while a server of it is being destroyed; delete it once the server is gone",
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('is being destroyed');
    expect(navigate).not.toHaveBeenCalled();
  });
});
