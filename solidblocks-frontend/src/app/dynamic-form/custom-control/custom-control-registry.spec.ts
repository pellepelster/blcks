import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { provideCustomControl } from './custom-control';
import { CustomControlRegistry } from './custom-control-registry';

@Component({ selector: 'blcks-demo', template: '' })
class Demo {}

describe('CustomControlRegistry', () => {
  it('resolves a registered type and is undefined otherwise', () => {
    TestBed.configureTestingModule({ providers: [provideCustomControl('demo', Demo)] });
    const registry = TestBed.inject(CustomControlRegistry);

    expect(registry.resolve('demo')).toBe(Demo);
    expect(registry.resolve('unknown')).toBeUndefined();
  });

  it('is empty when no controls are registered', () => {
    TestBed.configureTestingModule({});
    expect(TestBed.inject(CustomControlRegistry).resolve('demo')).toBeUndefined();
  });
});
