import { Injectable, signal } from '@angular/core';
import Keycloak from 'keycloak-js';

import { environment } from '../../environments/environment';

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

  /** Redirects to the Keycloak login page. */
  login(): Promise<void> {
    return this.keycloak.login({ redirectUri: window.location.origin });
  }

  /** Logs out and returns to the app. */
  logout(): Promise<void> {
    return this.keycloak.logout({ redirectUri: window.location.origin });
  }

  /**
   * Returns a fresh access token (refreshing if it is about to expire), or
   * `undefined` when the user is not authenticated.
   */
  async getToken(): Promise<string | undefined> {
    if (!this.keycloak.authenticated) {
      return undefined;
    }
    try {
      await this.keycloak.updateToken(30);
    } catch {
      return undefined;
    }
    return this.keycloak.token;
  }
}
