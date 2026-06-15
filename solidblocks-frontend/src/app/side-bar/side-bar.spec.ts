import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { SideBar } from './side-bar';
import { Auth } from '../auth/auth';

describe('SideBar', () => {
  function configure(authenticated: boolean) {
    TestBed.configureTestingModule({
      imports: [SideBar],
      providers: [
        provideRouter([]),
        { provide: Auth, useValue: { authenticated: signal(authenticated) } },
      ],
    });
  }

  beforeEach(() => localStorage.clear());

  it('shows the Services link when authenticated', () => {
    configure(true);
    const fixture = TestBed.createComponent(SideBar);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Services');
  });

  it('hides the Services link when not authenticated', () => {
    configure(false);
    const fixture = TestBed.createComponent(SideBar);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Services');
  });

  it('toggles the collapsed state', () => {
    configure(true);
    const fixture = TestBed.createComponent(SideBar);
    const component = fixture.componentInstance as unknown as {
      collapsed: () => boolean;
      toggle: () => void;
    };

    expect(component.collapsed()).toBe(false);
    component.toggle();
    expect(component.collapsed()).toBe(true);
    expect(localStorage.getItem('blcks.sidebar.collapsed')).toBe('true');
  });
});
