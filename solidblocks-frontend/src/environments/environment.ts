import { Environment } from './environment.type';

/**
 * Default environment. Replaced at build time via `fileReplacements` for
 * specific environments (e.g. `environment.local.ts`). Only the `local`
 * environment exists for now.
 */
export const environment: Environment = {
  apiBaseUrl: '',
  keycloak: {
    url: 'http://localhost:8081',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
