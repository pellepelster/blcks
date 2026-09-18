import { Environment } from './environment.type';

/**
 * Local environment config. Points at the Keycloak instance from the local
 * docker compose stack (environments/local/docker-compose.core.yml) and the
 * `blcks` realm / `blcks-frontend` client provisioned via Terraform.
 *
 * The CLI downloads go through the dev-server proxy rather than straight at the
 * local caddy: it serves them under `static.blcks.local`, which resolves nowhere
 * on this machine (see `proxy.conf.json`).
 */
export const environment: Environment = {
  apiBaseUrl: '',
  cliDownloadBaseUrl: '/cli-download',
  cliEnvironment: 'local',
  tawk: { propertyId: '69ff194341a2fb1c35e31d43', widgetId: '1jo67lc9p' },
  keycloak: {
    url: 'http://localhost:8081',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
