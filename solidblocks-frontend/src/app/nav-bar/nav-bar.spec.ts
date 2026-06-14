import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { NavBar } from './nav-bar';
import { Auth } from '../auth/auth';
import { WhoamiResponse } from '../api';

describe('NavBar', () => {
  let httpTesting: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [NavBar],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Auth, useValue: { login: () => {}, logout: () => {} } },
      ],
    }).compileComponents();
    httpTesting = TestBed.inject(HttpTestingController);
  });

  function render(whoami: WhoamiResponse): HTMLElement {
    const fixture = TestBed.createComponent(NavBar);
    httpTesting.match((req) => req.url.includes('/whoami')).forEach((req) => req.flush(whoami));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows Log in when not authenticated', () => {
    const el = render({ authenticated: false });
    expect(el.textContent).toContain('Log in');
    expect(el.textContent).not.toContain('Log out');
  });

  it('shows the username and Log out when authenticated', () => {
    const el = render({ authenticated: true, username: 'alice' });
    expect(el.textContent).toContain('alice');
    expect(el.textContent).toContain('Log out');
  });
});
