import {
  createEnvironmentInjector,
  EnvironmentInjector,
  runInInjectionContext,
  signal,
} from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, Subject, throwError } from 'rxjs';

import { loaded, LoadTarget, poll } from './load';

describe('loaded', () => {
  it('creates the signals for a request and stores the value once it lands', () => {
    const result = loaded(of('value'), 'initial');

    expect(result.value()).toBe('value');
    expect(result.loading()).toBe(false);
    expect(result.error()).toBe(false);
  });

  it('keeps the initial value and flags the error when the request fails', () => {
    const result = loaded(
      throwError(() => new Error('nope')),
      'initial',
    );

    expect(result.value()).toBe('initial');
    expect(result.loading()).toBe(false);
    expect(result.error()).toBe(true);
  });

  it('runs onSuccess after the value landed', () => {
    let seen: string | undefined;
    const result = loaded(of('value'), 'initial', (value) => (seen = value));

    expect(seen).toBe('value');
    expect(result.value()).toBe('value');
  });
});

describe('poll', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  function createTarget(): LoadTarget<string | undefined> {
    return {
      loading: signal(true),
      error: signal(false),
      value: signal<string | undefined>(undefined),
    };
  }

  function runPoll(
    sourceFactory: () => Observable<string | undefined>,
    target: LoadTarget<string | undefined>,
  ): EnvironmentInjector {
    const injector = createEnvironmentInjector([], TestBed.inject(EnvironmentInjector));
    runInInjectionContext(injector, () => poll(sourceFactory, 10_000, target));
    return injector;
  }

  it('emits immediately and then on every interval tick', () => {
    let calls = 0;
    const target = createTarget();
    runPoll(() => of(`value-${calls++}`), target);

    expect(target.loading()).toBe(true);
    vi.advanceTimersByTime(0);
    expect(target.loading()).toBe(false);
    expect(target.value()).toBe('value-0');

    vi.advanceTimersByTime(10_000);
    expect(target.value()).toBe('value-1');

    vi.advanceTimersByTime(10_000);
    expect(target.value()).toBe('value-2');
    expect(target.loading()).toBe(false);
  });

  it('sets error on a failed tick and recovers on the next success', () => {
    let calls = 0;
    const target = createTarget();
    runPoll(() => (calls++ === 0 ? throwError(() => new Error('boom')) : of('recovered')), target);

    vi.advanceTimersByTime(0);
    expect(target.error()).toBe(true);
    expect(target.loading()).toBe(false);
    expect(target.value()).toBeUndefined();

    vi.advanceTimersByTime(10_000);
    expect(target.error()).toBe(false);
    expect(target.value()).toBe('recovered');
  });

  it('fetches right away when refresh emits', () => {
    let calls = 0;
    const target = createTarget();
    const refresh = new Subject<void>();
    const injector = createEnvironmentInjector([], TestBed.inject(EnvironmentInjector));
    runInInjectionContext(injector, () =>
      poll(() => of(`value-${calls++}`), 10_000, target, refresh),
    );

    vi.advanceTimersByTime(0);
    expect(target.value()).toBe('value-0');

    vi.advanceTimersByTime(4_000);
    refresh.next();
    expect(target.value()).toBe('value-1');

    // the interval keeps its own rhythm, the refresh does not reset it
    vi.advanceTimersByTime(6_000);
    expect(target.value()).toBe('value-2');
  });

  it('stops polling when the injection context is destroyed', () => {
    let calls = 0;
    const target = createTarget();
    const injector = runPoll(() => of(`value-${calls++}`), target);

    vi.advanceTimersByTime(0);
    expect(calls).toBe(1);

    injector.destroy();
    vi.advanceTimersByTime(30_000);
    expect(calls).toBe(1);
    expect(target.value()).toBe('value-0');
  });
});
