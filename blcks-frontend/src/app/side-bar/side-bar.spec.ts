import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';

import { SideBar } from './side-bar';
import { Auth } from '../auth/auth';
import { HelpContext } from '../help/help-context';
import { WhoamiControllerService, WhoamiResponse } from '../api';

describe('SideBar', () => {
  // a click on a nav link navigates; with no route to match, the navigation fails after the test
  // ended and reaches a destroyed injector
  const routes = [{ path: '**', children: [] }];

  function configure(authenticated: boolean, whoami: WhoamiResponse) {
    TestBed.configureTestingModule({
      imports: [SideBar],
      providers: [
        provideRouter(routes),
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
        provideRouter(routes),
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

  describe('below the docking width', () => {
    function open(el: HTMLElement) {
      el.querySelector<HTMLButtonElement>('.topbar-toggle')!.click();
    }

    function createFixture() {
      configure(true, { authenticated: true, username: 'dk' });
      const fixture = TestBed.createComponent(SideBar);
      fixture.detectChanges();
      return fixture;
    }

    it('is closed at first, and says so on its toggle', () => {
      const el = createFixture().nativeElement as HTMLElement;
      const toggle = el.querySelector('.topbar-toggle')!;

      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(false);
      expect(el.querySelector('.sidebar-backdrop')).toBeNull();
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(toggle.getAttribute('aria-label')).toBe('Open the navigation');
      expect(toggle.getAttribute('aria-controls')).toBe(el.querySelector('.sidebar')?.id);
    });

    it('opens from the toggle and takes the focus', () => {
      const fixture = createFixture();
      const el = fixture.nativeElement as HTMLElement;
      document.body.appendChild(el);

      open(el);
      fixture.detectChanges();

      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(true);
      expect(el.querySelector('.sidebar-backdrop')).not.toBeNull();
      expect(el.querySelector('.topbar-toggle')?.getAttribute('aria-expanded')).toBe('true');
      expect(el.querySelector('.topbar-toggle')?.getAttribute('aria-label')).toBe(
        'Close the navigation',
      );
      expect(document.activeElement).toBe(el.querySelector('.sidebar'));
      el.remove();
    });

    it('closes from the backdrop and gives the focus back to the toggle', () => {
      const fixture = createFixture();
      const el = fixture.nativeElement as HTMLElement;
      document.body.appendChild(el);
      open(el);
      fixture.detectChanges();

      el.querySelector<HTMLElement>('.sidebar-backdrop')!.click();
      fixture.detectChanges();

      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(false);
      expect(document.activeElement).toBe(el.querySelector('.topbar-toggle'));
      el.remove();
    });

    it('closes on Escape, but not while a dialog is open', () => {
      const fixture = createFixture();
      const el = fixture.nativeElement as HTMLElement;
      open(el);
      fixture.detectChanges();

      const dialog = document.createElement('div');
      dialog.setAttribute('role', 'dialog');
      document.body.appendChild(dialog);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(true);

      dialog.remove();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      fixture.detectChanges();
      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(false);
    });

    it('closes on a click on a link, also the link of the open page', async () => {
      const fixture = createFixture();
      const el = fixture.nativeElement as HTMLElement;
      open(el);
      fixture.detectChanges();

      el.querySelector<HTMLElement>('a[href="/domains"] .nav-text')!.click();
      // let the navigation the click starts end inside the test
      await fixture.whenStable();
      fixture.detectChanges();

      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(false);
    });

    it('closes when the help drawer opens, so only one lies over the content', () => {
      const fixture = createFixture();
      const el = fixture.nativeElement as HTMLElement;
      open(el);
      fixture.detectChanges();

      TestBed.inject(HelpContext).show();
      fixture.detectChanges();

      expect(el.querySelector('.sidebar')?.classList.contains('open')).toBe(false);
    });
  });

  it('shows no log in button or user chip when signed out', () => {
    configure(false, { authenticated: false });
    const el = create();
    expect(el.textContent).not.toContain('Log in');
    expect(el.querySelector('.user-chip')).toBeNull();
  });
});
