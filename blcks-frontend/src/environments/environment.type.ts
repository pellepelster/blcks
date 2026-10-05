export interface Environment {
  apiBaseUrl: string;
  cliDownloadBaseUrl: string;
  cliEnvironment: 'prod' | 'test' | 'local';
  tawk: { propertyId: string; widgetId: string } | null;
  keycloak: {
    url: string;
    realm: string;
    clientId: string;
  };
}
