import { Environment } from './environment.type';

/**
 * Local environment config. Points at the Keycloak instance from the local
 * docker compose stack (environments/local/docker-compose.core.yml) and the
 * `blcks` realm / `blcks-frontend` client provisioned via Terraform.
 */
export const environment: Environment = {
  apiBaseUrl: '',
  keycloak: {
    url: 'http://localhost:8081',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
