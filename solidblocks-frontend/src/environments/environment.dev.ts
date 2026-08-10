import { Environment } from './environment.type';

/**
 * Dev environment config. The console is served at console.<root domain>
 * behind caddy; Keycloak is reached through its proxied public address (the
 * `blcks` realm and `blcks-frontend` client are provisioned via
 * `mise env:dev:keycloak:apply`).
 */
export const environment: Environment = {
  apiBaseUrl: 'https://api.blcks-test.de',
  keycloak: {
    url: 'https://idp.blcks-test.de',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
