import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { ServiceActivityLog } from './service-activity-log';
import {
  ActivityLogControllerService,
  PagedResponseActivityLogResponse,
  DeploymentResponse,
  DeploymentsControllerService,
} from '../../api';
import { Translations } from '../../i18n';
import { pageOf } from '../../shared/testing/paged';

/**
 * The tab adds two things to the shared table: the service the route names as the scope, and the
 * environments it runs in as a choice, because each of them is a rollout with a log of its own.
 */
describe('ServiceActivityLog', () => {
  beforeEach(() => vi.useFakeTimers());

  afterEach(() => {
    TestBed.inject(Translations).setLocale('en');
    vi.useRealTimers();
  });

  const empty: PagedResponseActivityLogResponse = { items: [], total: 0, page: 0, pageSize: 50 };

  /** What the deployments endpoint answers: one active rollout of this service, in prod. */
  const deployment = (environmentId: string, environmentName: string) =>
    ({
      id: `dep-${environmentId}`,
      service: { id: 'svc-1' },
      environment: { id: environmentId, name: environmentName },
    }) as unknown as DeploymentResponse;

  function configure(deployments: DeploymentResponse[] = []) {
    const listActivityLog = vi.fn(() => of(empty));
    const listTenantActivityLog = vi.fn(() => of(empty));
    const listDeployments = vi.fn(() => of(pageOf(deployments)));
    TestBed.configureTestingModule({
      imports: [ServiceActivityLog],
      providers: [
        {
          provide: ActivityLogControllerService,
          useValue: { listActivityLog, listTenantActivityLog },
        },
        { provide: DeploymentsControllerService, useValue: { listDeployments } },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'svc-1' }), data: {} } },
        },
      ],
    });
    return { listActivityLog, listTenantActivityLog, listDeployments };
  }

  function create() {
    const fixture = TestBed.createComponent(ServiceActivityLog);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
    return fixture;
  }

  it('reads the log of the service the route names', () => {
    const { listActivityLog, listTenantActivityLog } = configure();
    create();
    expect(listActivityLog).toHaveBeenCalledWith('svc-1', 0, 50, undefined, undefined);
    expect(listTenantActivityLog).not.toHaveBeenCalled();
  });

  /**
   * Every environment first, because that is the only log the service's own lines are in - a
   * create or an update happened to the service and in no environment.
   */
  it('offers every environment the service runs in, and all of them together', () => {
    configure([deployment('env-prod', 'prod'), deployment('env-dev', 'dev')]);

    const select = (create().nativeElement as HTMLElement).querySelector('select');

    expect(Array.from(select?.options ?? []).map((option) => option.textContent?.trim())).toEqual([
      'all',
      'dev',
      'prod',
    ]);
  });

  it('narrows the log to the environment the reader picks', () => {
    const { listActivityLog } = configure([deployment('env-prod', 'prod')]);
    const fixture = create();

    const select = (fixture.nativeElement as HTMLElement).querySelector(
      'select',
    ) as HTMLSelectElement;
    select.value = 'env-prod';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(listActivityLog).toHaveBeenLastCalledWith('svc-1', 0, 50, undefined, 'env-prod');
  });

  /** A service deployed nowhere has nothing to pick between, so it is offered nothing. */
  it('offers no picker for a service that runs nowhere', () => {
    configure();
    expect((create().nativeElement as HTMLElement).querySelector('select')).toBeNull();
  });

  // The head says whose log this is, and that a rollout's entries count as the service's.
  it('says the log covers the service and its deployments', () => {
    configure();
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'this service and on each of its deployments',
    );
  });

  it('translates the description', () => {
    configure();
    TestBed.inject(Translations).setLocale('de');
    expect((create().nativeElement as HTMLElement).textContent).toContain(
      'diesem Service und an jedem seiner Deployments',
    );
  });
});
