import { Injectable, signal } from '@angular/core';
import Keycloak from 'keycloak-js';

import { environment } from '../../environments/environment';

const REAUTH_MARKER_KEY = 'blcks.reauth';
/**
 * How long after an automatic re-authentication a fresh 401 is treated as a loop
 * rather than as a new expiry.
 */
const REAUTH_LOOP_WINDOW_MS = 30_000;

/** Session storage is unavailable in private mode; a missing marker just means "no recent attempt". */
function lastReauthAttempt(): number {
  try {
    return Number(sessionStorage.getItem(REAUTH_MARKER_KEY)) || 0;
  } catch {
    return 0;
  }
}

function markReauthAttempt(): void {
  try {
    sessionStorage.setItem(REAUTH_MARKER_KEY, String(Date.now()));
  } catch {
    // Without the marker the loop guard is inert, which is no worse than before.
  }
}

/**
 * Wraps the Keycloak JS adapter: handles initialization, login/logout and
 * access-token retrieval for outgoing backend requests.
 */
@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly keycloak = new Keycloak({
    url: environment.keycloak.url,
    realm: environment.keycloak.realm,
    clientId: environment.keycloak.clientId,
  });

  /** Whether the user is currently authenticated. */
  readonly authenticated = signal(false);
  /** The authenticated user's preferred username, if available. */
  readonly username = signal<string | undefined>(undefined);
  /** The user's account language from the token's `locale` claim, if available. */
  readonly localeClaim = signal<string | undefined>(undefined);

  /** Runs once on startup (see blcks.config.ts app initializer). */
  async init(): Promise<void> {
    try {
      const authenticated = await this.keycloak.init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
      });
      this.authenticated.set(authenticated);
      this.username.set(this.keycloak.tokenParsed?.['preferred_username']);
      this.localeClaim.set(this.keycloak.tokenParsed?.['locale']);
    } catch (error) {
      // Keep the app usable even if Keycloak is unreachable in local dev.
      console.error('Keycloak initialization failed', error);
    }
  }

  /** Redirects to the Keycloak login page, returning to the current page afterwards. */
  login(): Promise<void> {
    return this.keycloak.login({ redirectUri: window.location.href });
  }

  /** Logs out and returns to the app's start page. */
  logout(): Promise<void> {
    return this.keycloak.logout({ redirectUri: window.location.origin });
  }

  /**
   * Returns a fresh access token (refreshing if it is about to expire), or
   * `undefined` when the user is not authenticated. A failed refresh means the
   * session is gone, not that this one request should go out anonymously.
   */
  async getToken(): Promise<string | undefined> {
    if (!this.keycloak.authenticated) {
      return undefined;
    }
    try {
      await this.keycloak.updateToken(30);
    } catch {
      this.handleSessionExpired();
      return undefined;
    }
    return this.keycloak.token;
  }

  /**
   * Drops the local view of the session and bounces through Keycloak. Clearing
   * {@link authenticated} un-renders the app chrome and makes `authGuard` stop
   * admitting the user; silent SSO makes the redirect invisible when the SSO session
   * itself is still alive.
   *
   * Not every 401 is recoverable — a token rejected for a missing `email` claim or an
   * unknown tenant comes back rejected again — so an automatic re-auth that is itself
   * followed by a 401 within {@link REAUTH_LOOP_WINDOW_MS} stops instead of looping,
   * leaving the user on the landing page with a working login button. The marker is
   * deliberately never cleared on a successful login: clearing it there would reset
   * the guard on every bounce and let the loop run forever.
   */
  handleSessionExpired(): void {
    if (!this.authenticated()) {
      return;
    }
    this.authenticated.set(false);
    this.username.set(undefined);

    if (Date.now() - lastReauthAttempt() < REAUTH_LOOP_WINDOW_MS) {
      return;
    }
    markReauthAttempt();
    this.keycloak.login({ redirectUri: window.location.href });
  }
}
