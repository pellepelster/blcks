import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { vi } from 'vitest';

import { Auth } from './auth';

interface FakeKeycloak {
  authenticated: boolean;
  token?: string;
  updateToken: (minValidity: number) => Promise<boolean>;
  login: (options?: { redirectUri?: string; locale?: string }) => Promise<void>;
}

describe('Auth', () => {
  // The adapter is constructed in a field initializer, so the fake is swapped in
  // afterwards; `keycloak` is private to callers but not at runtime.
  function auth(keycloak: Partial<FakeKeycloak>) {
    const service = TestBed.inject(Auth);
    (service as unknown as { keycloak: Partial<FakeKeycloak> }).keycloak = keycloak;
    return service;
  }

  beforeEach(() => sessionStorage.clear());

  it('returns the token once the adapter has refreshed it', async () => {
    const service = auth({
      authenticated: true,
      token: 'fresh-token',
      updateToken: vi.fn().mockResolvedValue(true),
    });

    expect(await service.getToken()).toBe('fresh-token');
  });

  it('returns no token when the user was never signed in', async () => {
    const updateToken = vi.fn();
    const service = auth({ authenticated: false, updateToken });

    expect(await service.getToken()).toBeUndefined();
    expect(updateToken).not.toHaveBeenCalled();
  });

  it('ends the session and re-authenticates when the refresh fails', async () => {
    const login = vi.fn().mockResolvedValue(undefined);
    const service = auth({
      authenticated: true,
      updateToken: vi.fn().mockRejectedValue(new Error('refresh token expired')),
      login,
    });
    service.authenticated.set(true);

    expect(await service.getToken()).toBeUndefined();

    expect(service.authenticated()).toBe(false);
    expect(login).toHaveBeenCalledTimes(1);
  });

  it('returns to the current page after re-authenticating', () => {
    const login = vi.fn().mockResolvedValue(undefined);
    const service = auth({ authenticated: true, login });
    service.authenticated.set(true);

    service.handleSessionExpired();

    expect(login).toHaveBeenCalledWith({ redirectUri: window.location.href, locale: 'en' });
  });

  // Without this, a token the server keeps rejecting (a missing email claim, an
  // unknown tenant) would bounce through Keycloak forever.
  it('stops re-authenticating when a fresh session is rejected again straight away', () => {
    const login = vi.fn().mockResolvedValue(undefined);
    const service = auth({ authenticated: true, login });

    service.authenticated.set(true);
    service.handleSessionExpired();
    expect(login).toHaveBeenCalledTimes(1);

    // Keycloak sent the user back signed in, and the very next call 401s again.
    service.authenticated.set(true);
    service.handleSessionExpired();

    expect(service.authenticated()).toBe(false);
    expect(login).toHaveBeenCalledTimes(1);
  });

  // The chrome is gone once `authenticated` flips, but guards only run on navigation, so the
  // user would otherwise be left on a bare page with no way to sign in again.
  it('sends the user to the landing page when it stops re-authenticating', () => {
    const login = vi.fn().mockResolvedValue(undefined);
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const service = auth({ authenticated: true, login });

    service.authenticated.set(true);
    service.handleSessionExpired();
    expect(navigateByUrl).not.toHaveBeenCalled();

    service.authenticated.set(true);
    service.handleSessionExpired();

    expect(navigateByUrl).toHaveBeenCalledWith('/');
  });

  it('ignores an expired session when already signed out', () => {
    const login = vi.fn();
    const service = auth({ authenticated: false, login });

    service.handleSessionExpired();

    expect(login).not.toHaveBeenCalled();
  });
});
