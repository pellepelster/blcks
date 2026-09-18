import { Environment } from './environment.type';

export const environment: Environment = {
  apiBaseUrl: 'https://api.blcks-test.de',
  cliDownloadBaseUrl: 'https://static.blcks-test.de',
  cliEnvironment: 'test',
  tawk: { propertyId: '69ff194341a2fb1c35e31d43', widgetId: '1jo67lc9p' },
  keycloak: {
    url: 'https://idp.blcks-test.de',
    realm: 'blcks',
    clientId: 'blcks-frontend',
  },
};
