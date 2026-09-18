import { Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import Keycloak from 'keycloak-js';

import { environment } from '../../environments/environment';
import { Translations } from '../i18n';

const REAUTH_MARKER_KEY = 'blcks.reauth';

/**
 * How long keycloak-js waits for its third-party cookie probe, an invisible iframe on the realm,
 * before it gives up. The library's own default is 10 seconds, and because the app renders nothing
 * until {@link Auth.init} answers, a realm that cannot answer the probe costs every reader ten
 * blank seconds. The local stack cannot answer it: the endpoint is a 404 there, and the realm's
 * `frame-ancestors` refuses the console's origin.
 *
 * Shortening the wait does not change what a timed-out probe costs, only how long it costs it. On
 * a timeout keycloak-js rejects `init`, so nothing after the probe runs and the reader is treated
 * as signed out until they sign in again - which is what the catch below already allowed for. A
 * probe that answers is unaffected, whether it reports support or reports none.
 */
const THIRD_PARTY_COOKIE_PROBE_MS = 2_500;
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

@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly router = inject(Router);
  private readonly translations = inject(Translations);
  private readonly keycloak = new Keycloak({
    url: environment.keycloak.url,
    realm: environment.keycloak.realm,
    clientId: environment.keycloak.clientId,
  });

  readonly authenticated = signal(false);
  /** The user's account language from the token's `locale` claim, if available. */
  readonly localeClaim = signal<string | undefined>(undefined);
  /**
   * When the user last signed in, the token's `auth_time` claim in seconds. It changes with each
   * login and stays the same across reloads and token refreshes, so it tells one login from the next.
   */
  readonly authTime = signal<number | undefined>(undefined);

  /**
   * Runs once on startup (see blcks.config.ts app initializer), and the app renders nothing until
   * it answers, so everything it waits for is a blank page for the reader.
   */
  async init(): Promise<void> {
    try {
      const authenticated = await this.keycloak.init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
        messageReceiveTimeout: THIRD_PARTY_COOKIE_PROBE_MS,
      });
      this.authenticated.set(authenticated);
      this.localeClaim.set(this.keycloak.tokenParsed?.['locale']);
      this.authTime.set(this.keycloak.tokenParsed?.auth_time);
    } catch (error) {
      // Keep the app usable even if Keycloak is unreachable in local dev.
      console.error('Keycloak initialization failed', error);
    }
  }

  /** Opens the Keycloak login in the language of the console (`ui_locales`). */
  login(): Promise<void> {
    return this.keycloak.login({
      redirectUri: window.location.href,
      locale: this.translations.locale(),
    });
  }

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
   * {@link authenticated} un-renders the app chrome and stops `authGuard` admitting the user;
   * silent SSO makes the redirect invisible while the SSO session is alive.
   *
   * Not every 401 is recoverable - a token rejected for a missing `email` claim comes back
   * rejected - so a re-auth followed by another 401 within {@link REAUTH_LOOP_WINDOW_MS} stops and
   * sends the user to the landing page, which has a working login button. The marker is never
   * cleared on a successful login, because that would reset the guard on every bounce.
   */
  handleSessionExpired(): void {
    if (!this.authenticated()) {
      return;
    }
    this.authenticated.set(false);

    if (Date.now() - lastReauthAttempt() < REAUTH_LOOP_WINDOW_MS) {
      this.router.navigateByUrl('/');
      return;
    }
    markReauthAttempt();
    this.keycloak.login({ redirectUri: window.location.href, locale: this.translations.locale() });
  }
}
