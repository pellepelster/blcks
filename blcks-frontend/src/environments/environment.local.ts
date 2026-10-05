import { Environment } from './environment.type';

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
