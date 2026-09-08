import { Environment } from './environment.type';

export const environment: Environment = {
  apiBaseUrl: 'https://api.blcks.de',
  cliDownloadBaseUrl: 'https://static.blcks.de',
  keycloak: {
    url: 'https://idp.blcks.de',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
