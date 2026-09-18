import { Environment } from './environment.type';

export const environment: Environment = {
  apiBaseUrl: 'https://api.blcks-test.de',
  cliDownloadBaseUrl: 'https://static.blcks-test.de',
  cliEnvironment: 'test',
  keycloak: {
    url: 'https://idp.blcks-test.de',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
