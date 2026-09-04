import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { SideBar } from './side-bar';
import { Auth } from '../auth/auth';
import { WhoamiControllerService, WhoamiResponse } from '../api';

describe('SideBar', () => {
  function configure(authenticated: boolean, whoami: WhoamiResponse) {
    TestBed.configureTestingModule({
      imports: [SideBar],
      providers: [
        provideRouter([]),
        {
          provide: Auth,
          useValue: { authenticated: signal(authenticated), login: () => {}, logout: () => {} },
        },
        { provide: WhoamiControllerService, useValue: { whoami: () => of(whoami) } },
      ],
    });
  }

  function create() {
    const fixture = TestBed.createComponent(SideBar);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => localStorage.clear());

  it('shows the navigation links when authenticated', () => {
    configure(true, { authenticated: true, username: 'dk' });
    const el = create();
    expect(el.textContent).toContain('Home');
    expect(el.textContent).toContain('Services');
    expect(el.textContent).toContain('Pages');
    expect(el.textContent).toContain('Domains');
    expect(el.textContent).toContain('Java Spring');
    expect(el.textContent).toContain('Environments');
    expect(el.textContent).toContain('Deployments');
    expect(el.textContent).toContain('Servers');
    // the machines list is a top level item, not one of the service types
    const servers = el.querySelector('a[href="/servers"]');
    expect(servers?.textContent).toContain('Servers');
    expect(servers?.classList.contains('nav-sub-item')).toBe(false);
  });

  it('nests the service types under the services item', () => {
    configure(true, { authenticated: true, username: 'dk' });
    const el = create();

    const services = el.querySelector('a[href="/services"]');
    expect(services?.textContent).toContain('Services');
    // the parent is a top level item, the types below it are not
    expect(services?.classList.contains('nav-sub-item')).toBe(false);
    for (const type of ['/services/pages', '/services/java-spring']) {
      expect(el.querySelector(`a[href="${type}"]`)?.classList.contains('nav-sub-item')).toBe(true);
    }
  });

  it('hides the navigation links when not authenticated', () => {
    configure(false, { authenticated: false });
    expect(create().textContent).not.toContain('Domains');
  });

  it('shows the user chip and log out when signed in', () => {
    configure(true, { authenticated: true, username: 'dk', tenant: 'tenant1' });
    const el = create();
    expect(el.textContent).toContain('dk');
    expect(el.textContent).toContain('tenant1');
    expect(el.querySelector('.logout')).not.toBeNull();
  });

  // the logout button is the only one there is, and whoami is not what decides whether the
  // session exists - a 500 from it must not strand a signed-in user in the console
  it('keeps the navigation and log out when whoami fails but the session stands', () => {
    TestBed.configureTestingModule({
      imports: [SideBar],
      providers: [
        provideRouter([]),
        {
          provide: Auth,
          useValue: { authenticated: signal(true), login: () => {}, logout: () => {} },
        },
        {
          provide: WhoamiControllerService,
          useValue: { whoami: () => throwError(() => new Error('boom')) },
        },
      ],
    });

    const el = create();

    expect(el.textContent).toContain('Domains');
    expect(el.querySelector('.logout')).not.toBeNull();
  });

  it('shows no log in button or user chip when signed out', () => {
    configure(false, { authenticated: false });
    const el = create();
    expect(el.textContent).not.toContain('Log in');
    expect(el.querySelector('.user-chip')).toBeNull();
  });
});
