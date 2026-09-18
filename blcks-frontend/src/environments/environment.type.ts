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
  /**
   * Base url the CLI page builds its download links from, without a trailing
   * slash. The binaries live under `<base>/cli/<file>` on the static host, which
   * is `https://static.<root domain>` for deployed builds.
   *
   * Local development uses the relative `/cli-download` instead, because
   * `static.blcks.local` resolves nowhere: the dev-server proxy forwards that
   * prefix to the local caddy with the host header the static route matches on
   * (see `proxy.conf.json`).
   */
  cliDownloadBaseUrl: string;
  /**
   * The `BLCKS_ENV` the CLI needs to reach this console's backend: `prod`, `test` or `local`, the
   * names in `blcks-cli/internal/environment`. The CLI uses `prod` when it is told nothing, so the
   * CLI page only prints `BLCKS_ENV` for the other two.
   */
  cliEnvironment: 'prod' | 'test' | 'local';
  /**
   * The Tawk.to chat widget shown on every page, or null for none. The ids are the two path
   * segments of the embed url `https://embed.tawk.to/<propertyId>/<widgetId>`. The console's
   * content security policy allows Tawk's hosts (see `CaddyProxyManager.consoleContentSecurityPolicy`).
   */
  tawk: { propertyId: string; widgetId: string } | null;
  keycloak: {
    url: string;
    realm: string;
    clientId: string;
  };
}
