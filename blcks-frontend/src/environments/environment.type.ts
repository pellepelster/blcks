/**
 * Shape of the per-environment configuration. Lives in its own file so that the
 * `fileReplacements` build step can swap `environment.ts` for an environment
 * specific file without breaking this type import.
 */
export interface Environment {
  keycloak: {
    url: string;
    realm: string;
    clientId: string;
  };
}
