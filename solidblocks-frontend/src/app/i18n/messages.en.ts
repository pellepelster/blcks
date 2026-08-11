import { plural } from './message-format';

/**
 * English catalog — the source of truth for the message shape. Every other locale is
 * declared `: Messages`, so a missing or misspelled key there is a compile error.
 *
 * Keys are `<feature>.<component>.<role>`: the feature folder under `src/app` (plus
 * one cross-cutting `common` for the shared shells), the component within it, and the
 * role the string plays — `subtitle`, `errorText`, `count` — never the English
 * wording, so re-phrasing copy never renames a key. Reuse keys within a feature, never
 * across features: two nouns that share an English word usually diverge in German.
 *
 * Counted messages are wrapped in `plural()` and read via `Translations.plural()`,
 * which picks the CLDR category for the active locale — never write `{count} things`
 * as a bare string.
 *
 * Do NOT add `as const`: it would infer literal types and make every translated
 * string unassignable to `Messages`.
 */
export const en = {
  common: {
    loading: 'Loading…',
    list: {
      errorText: 'Could not load data.',
      emptyText: 'Nothing here yet.',
    },
  },
  activityLog: {
    list: {
      subtitle: 'activity for the current tenant',
      count: plural({ one: '{count} entry', other: '{count} entries' }),
    },
  },
  deployments: {
    list: {
      subtitle: 'service deployments',
      count: plural({ one: '{count} deployment', other: '{count} deployments' }),
    },
    wizard: {
      subtitle: 'Deploy a service to an environment',
    },
  },
  domains: {
    list: {
      subtitle: 'domains',
      count: plural({ one: '{count} domain', other: '{count} domains' }),
    },
    view: {
      subtitle: 'domain',
    },
  },
  pages: {
    list: {
      subtitle: 'page services',
      count: plural({ one: '{count} page service', other: '{count} page services' }),
    },
    view: {
      subtitle: 'pages',
    },
  },
  servers: {
    list: {
      subtitle: 'provisioned servers',
      count: plural({ one: '{count} server', other: '{count} servers' }),
    },
    add: {
      subtitle: 'choose a server type to provision',
    },
  },
  services: {
    listOverview: {
      subtitle: 'managed service instances',
      count: plural({ one: '{count} managed service', other: '{count} managed services' }),
    },
    wizard: {
      subtitle: 'Choose a service type',
    },
  },
};

export type Messages = typeof en;
