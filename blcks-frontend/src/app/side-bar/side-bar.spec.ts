import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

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
    expect(el.textContent).toContain('Pages');
    expect(el.textContent).toContain('Domains');
    expect(el.textContent).toContain('Java Spring');
    expect(el.textContent).toContain('Environments');
    expect(el.textContent).toContain('Deployments');
    expect(el.textContent).not.toContain('Services');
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

  it('shows no log in button or user chip when signed out', () => {
    configure(false, { authenticated: false });
    const el = create();
    expect(el.textContent).not.toContain('Log in');
    expect(el.querySelector('.user-chip')).toBeNull();
  });
});
