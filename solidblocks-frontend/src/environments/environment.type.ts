/**
 * Shape of the per-environment configuration. Lives in its own file so that the
 * `fileReplacements` build step can swap `environment.ts` for an environment
 * specific file without breaking this type import.
 */
export interface Environment {
  /**
   * Base url of the generated API client; empty for same-origin relative calls
   * (local development through the dev-server proxy), the absolute
   * `https://api.<root domain>` address for deployed builds, where the console
   * host serves only static files.
   */
  apiBaseUrl: string;
  keycloak: {
    url: string;
    realm: string;
    clientId: string;
  };
}
