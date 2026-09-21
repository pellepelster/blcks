import { Component, Signal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ArtifactConfigurationOption, ArtifactResponse } from '../../api';
import { ArtifactUpload } from './artifact-upload';
import { DynamicFormModel } from '../dynamic-form-model';
import { pageOf } from '../../shared/testing/paged';

const OPTION: ArtifactConfigurationOption = {
  type: 'artifact',
  attribute: 'artifact',
  artifactType: 'application-jar',
  title: 'Application archive',
  required: false,
  readonly: false,
  accept: '.jar,.zip',
  maxSizeBytes: 100,
};

function artifact(overrides: Partial<ArtifactResponse> = {}): ArtifactResponse {
  return {
    id: 'artifact-1',
    resourceId: 'abc123',
    service: 'svc-1',
    name: 'application-jar',
    generation: 1,
    filename: 'app.jar',
    sizeBytes: 2048,
    sha256: 'a'.repeat(64),
    created: '2026-08-20T10:00:00Z',
    referenced: false,
    ...overrides,
  };
}

@Component({
  selector: 'blcks-test-host',
  imports: [ArtifactUpload],
  template: `<blcks-artifact-upload [option]="option" [control]="control" field="artifact" />`,
  providers: [{ provide: DynamicFormModel, useExisting: TestHost }],
})
class TestHost implements DynamicFormModel {
  readonly option = OPTION;
  readonly control = new FormControl('');
  readonly model: Signal<Record<string, unknown>> = signal({});
  readonly serviceType = signal('java-spring');
  readonly serviceId = signal<string | undefined>('svc-1');
}

describe('ArtifactUpload', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TestHost],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(artifacts: ArtifactResponse[], selected = '') {
    const fixture = TestBed.createComponent(TestHost);
    fixture.componentInstance.control.setValue(selected);
    fixture.detectChanges();
    httpTesting
      .match((req) => req.url.endsWith('/services/svc-1/artifacts/application-jar'))
      .forEach((req) => req.flush(pageOf(artifacts)));
    fixture.detectChanges();
    return fixture;
  }

  it('shows the selected file with its upload number and size', () => {
    const el = render([artifact({ id: 'artifact-2', generation: 2 }), artifact()], 'artifact-2')
      .nativeElement as HTMLElement;

    expect(el.textContent).toContain('Upload 2');
    expect(el.textContent).toContain('app.jar');
    expect(el.textContent).toContain('2.0 kB');
  });

  /** Rolling back is deploying an earlier service version, not re-picking a file here. */
  it('offers no generation picker, only the file the service runs', () => {
    const el = render([artifact({ id: 'artifact-2', generation: 2 }), artifact()], 'artifact-2')
      .nativeElement as HTMLElement;

    expect(el.querySelector('select')).toBeNull();
    expect(el.textContent).not.toContain('Upload 1');
  });

  it('shows the saved selection rather than the newest upload', () => {
    const el = render([artifact({ id: 'artifact-2', generation: 2 }), artifact()], 'artifact-1')
      .nativeElement as HTMLElement;

    expect(el.textContent).toContain('Upload 1');
    expect(el.textContent).not.toContain('Upload 2');
  });

  it('says nothing is uploaded yet when the service has no files', () => {
    const el = render([]).nativeElement as HTMLElement;

    expect(el.textContent).toContain('Nothing uploaded yet');
  });

  it('shows the uploaded file without saving it, so the form has to be submitted', () => {
    const fixture = render([]);
    const host = fixture.componentInstance;

    const input = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type=file]',
    ) as HTMLInputElement;
    const file = new File(['jar'], 'app.jar');
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));

    httpTesting
      .expectOne(
        (req) =>
          req.method === 'POST' && req.url.endsWith('/services/svc-1/artifacts/application-jar'),
      )
      .flush(artifact({ id: 'artifact-2', generation: 2 }));
    fixture.detectChanges();

    expect(host.control.value).toBe('artifact-2');
    expect(host.control.dirty).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Upload 2');
  });

  it('says what the backend answered when it refused the upload, not our own words', () => {
    const fixture = render([]);

    const input = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type=file]',
    ) as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'app.jar')] });
    input.dispatchEvent(new Event('change'));

    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(
        { errors: [{ code: 'QUOTA', field: '', message: 'The storage quota is used up.' }] },
        { status: 409, statusText: 'conflict' },
      );
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('The storage quota is used up.');
    expect(el.textContent).not.toContain('Could not upload the file.');
  });

  it('falls back to its own words when a refused upload carries no message', () => {
    const fixture = render([]);

    const input = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type=file]',
    ) as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'app.jar')] });
    input.dispatchEvent(new Event('change'));

    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush(null, { status: 500, statusText: 'error' });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Could not upload the file.',
    );
  });

  it('refuses a file larger than the option allows without uploading it', () => {
    const fixture = render([]);

    const input = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type=file]',
    ) as HTMLInputElement;
    // the option caps uploads at 100 bytes
    const file = new File(['x'.repeat(200)], 'app.jar');
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting.expectNone((req) => req.method === 'POST');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('larger than');
  });

  it('accepts a file whose suffix differs only in case', () => {
    const fixture = render([]);

    const input = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type=file]',
    ) as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'app.JAR')] });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting
      .expectOne((req) => req.method === 'POST')
      .flush({
        id: 'a-2',
        resourceId: 'art-2',
        service: '1',
        name: 'application-jar',
        generation: 2,
        filename: 'app.JAR',
        contentType: 'application/java-archive',
        sizeBytes: 1,
        sha256: 'ff',
        created: '2026-08-09T10:00:00Z',
        referenced: false,
      });
  });

  it('refuses a file whose type the option does not accept', () => {
    const fixture = render([]);

    const input = (fixture.nativeElement as HTMLElement).querySelector(
      'input[type=file]',
    ) as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'notes.txt')] });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    httpTesting.expectNone((req) => req.method === 'POST');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('.jar');
  });
});
