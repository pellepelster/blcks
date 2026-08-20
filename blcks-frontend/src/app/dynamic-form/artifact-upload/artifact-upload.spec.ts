import { Component, Signal, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { ArtifactConfigurationOption, ArtifactResponse } from '../../api';
import { ArtifactUpload } from './artifact-upload';
import { DynamicFormModel } from '../dynamic-form-model';

const OPTION: ArtifactConfigurationOption = {
  type: 'artifact',
  attribute: 'artifact',
  artifactType: 'application-jar',
  title: 'Application JAR',
  required: false,
  readonly: false,
  accept: '.jar',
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
    pinned: false,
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

  function render(artifacts: ArtifactResponse[]) {
    const fixture = TestBed.createComponent(TestHost);
    fixture.detectChanges();
    httpTesting
      .match((req) => req.url.endsWith('/services/svc-1/artifacts/application-jar'))
      .forEach((req) => req.flush(artifacts));
    fixture.detectChanges();
    return fixture;
  }

  it('lists the stored generations with their file name and size', () => {
    const el = render([artifact({ generation: 2, filename: 'app.jar' }), artifact()])
      .nativeElement as HTMLElement;

    expect(el.textContent).toContain('Version 2');
    expect(el.textContent).toContain('app.jar');
    expect(el.textContent).toContain('2.0 KiB');
  });

  it('says nothing is uploaded yet when the service has no files', () => {
    const el = render([]).nativeElement as HTMLElement;

    expect(el.textContent).toContain('Nothing uploaded yet');
  });

  it('selects the uploaded generation without saving it, so the form has to be submitted', () => {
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
