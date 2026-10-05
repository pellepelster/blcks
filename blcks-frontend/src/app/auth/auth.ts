import { Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import Keycloak from 'keycloak-js';

import { environment } from '../../environments/environment';
import { Translations } from '../i18n';

const REAUTH_MARKER_KEY = 'blcks.reauth';

const THIRD_PARTY_COOKIE_PROBE_MS = 2_500;
const REAUTH_LOOP_WINDOW_MS = 30_000;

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
  } catch {}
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
  readonly localeClaim = signal<string | undefined>(undefined);
  readonly authTime = signal<number | undefined>(undefined);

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
      console.error('Keycloak initialization failed', error);
    }
  }

  login(): Promise<void> {
    return this.keycloak.login({
      redirectUri: window.location.href,
      locale: this.translations.locale(),
    });
  }

  logout(): Promise<void> {
    return this.keycloak.logout({ redirectUri: window.location.origin });
  }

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
