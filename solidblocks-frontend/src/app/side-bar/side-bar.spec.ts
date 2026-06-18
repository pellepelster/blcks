import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { SideBar } from './side-bar';
import { Auth } from '../auth/auth';
import { Theme } from '../theme/theme';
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

  it('shows the Services link when authenticated', () => {
    configure(true, { authenticated: true, username: 'dk' });
    expect(create().textContent).toContain('Services');
  });

  it('hides the Services link when not authenticated', () => {
    configure(false, { authenticated: false });
    expect(create().textContent).not.toContain('Services');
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

  it('switches the theme via the segmented toggle', () => {
    configure(true, { authenticated: true, username: 'dk' });
    const fixture = TestBed.createComponent(SideBar);
    fixture.detectChanges();
    const theme = TestBed.inject(Theme);

    const dark = (fixture.nativeElement as HTMLElement).querySelectorAll(
      '.theme-segment',
    )[1] as HTMLButtonElement;
    dark.click();
    fixture.detectChanges();

    expect(theme.mode()).toBe('dark');
    expect(document.documentElement.getAttribute('data-bs-theme')).toBe('dark');
  });
});
