import { Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';

import { ConfigurationOption, ErrorMessageResponse } from '../../api';
import { provideCustomControl } from './custom-control';
import { CustomControlHost } from './custom-control-host';

@Component({
  selector: 'blcks-demo-control',
  template: `<span class="demo">{{ option().attribute }}|{{ field() }}|{{ serviceType() }}</span>`,
})
class DemoControl {
  readonly option = input.required<ConfigurationOption>();
  readonly control = input.required<FormControl>();
  readonly field = input.required<string>();
  readonly errors = input<ErrorMessageResponse[]>([]);
  readonly model = input<Record<string, unknown>>({});
  readonly serviceType = input<string>('');
}

describe('CustomControlHost', () => {
  function createHost(type: string) {
    TestBed.configureTestingModule({
      imports: [CustomControlHost],
      providers: [provideCustomControl('demo', DemoControl)],
    });
    const fixture = TestBed.createComponent(CustomControlHost);
    fixture.componentRef.setInput('option', { attribute: 'links', type, required: false });
    fixture.componentRef.setInput('control', new FormControl(null));
    fixture.componentRef.setInput('field', 'links');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders the registered control and passes the inputs through', () => {
    const el = createHost('demo');
    expect(el.querySelector('.demo')?.textContent).toContain('links|links');
  });

  it('shows a placeholder for an unregistered type', () => {
    const el = createHost('unknown');
    expect(el.querySelector('.demo')).toBeNull();
    expect(el.textContent).toContain('No control registered for "unknown"');
  });
});
