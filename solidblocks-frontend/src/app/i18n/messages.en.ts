import { plural } from './message-format';

/**
 * English catalog — the source of truth for the message shape. Every other locale is
 * declared `: Messages`, so a missing or misspelled key there is a compile error.
 *
 * Keys are `<feature>.<component>.<role>`: the feature folder under `src/app` (plus
 * one cross-cutting `common` for the shared shells and shared vocabulary), the
 * component within it, and the role the string plays — `title`, `errorText`, `count`
 * — never the English wording, so re-phrasing copy never renames a key. Reuse keys
 * within a feature, never across features: two nouns that share an English word
 * usually diverge in German. Vocabulary that is genuinely generic (table columns like
 * `Name`, the `Cancel` action) belongs under `common`.
 *
 * Counted messages are wrapped in `plural()` and read via `Translations.plural()`,
 * which picks the CLDR category for the active locale — never write `{count} things`
 * as a bare string. Messages carrying a `{name}` placeholder go through
 * `Translations.format()`; keep the whole sentence in one message so a locale can put
 * the placeholder where its grammar needs it.
 *
 * Do NOT add `as const`: it would infer literal types and make every translated
 * string unassignable to `Messages`.
 */
export const en = {
  common: {
    loading: 'Loading…',
    cancel: 'Cancel',
    close: 'Close',
    actions: 'Actions',
    list: {
      errorText: 'Could not load data.',
      emptyText: 'Nothing here yet.',
    },
    column: {
      name: 'Name',
      status: 'Status',
      health: 'Health',
      type: 'Type',
    },
  },
  activityLog: {
    list: {
      title: 'Activity log',
      subtitle: 'activity for the current tenant',
      count: plural({ one: '{count} entry', other: '{count} entries' }),
      errorText: 'Could not load the activity log.',
      emptyText: 'No activity yet.',
      column: {
        time: 'Time',
        severity: 'Severity',
        scope: 'Scope',
        message: 'Message',
      },
    },
  },
  deployments: {
    list: {
      title: 'Deployments',
      subtitle: 'service deployments',
      count: plural({ one: '{count} deployment', other: '{count} deployments' }),
      errorText: 'Could not load deployments.',
      emptyText: 'No deployments yet. Create your first one.',
      action: '+ New deployment',
      column: {
        service: 'Service',
        version: 'Version',
        servers: 'Servers',
        environment: 'Environment',
      },
    },
    wizard: {
      subtitle: 'Deploy a service to an environment',
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle: 'domains',
      count: plural({ one: '{count} domain', other: '{count} domains' }),
      errorText: 'Could not load domains.',
      emptyText: 'No domains yet. Add your first one.',
      action: '+ Add domain',
    },
    view: {
      subtitle: 'domain',
    },
  },
  pages: {
    list: {
      title: 'Pages',
      subtitle: 'page services',
      count: plural({ one: '{count} page service', other: '{count} page services' }),
      errorText: 'Could not load pages.',
      emptyText: 'No pages yet. Add your first one.',
      action: '+ Add page',
    },
    view: {
      subtitle: 'pages',
    },
  },
  servers: {
    list: {
      title: 'Servers',
      subtitle: 'provisioned servers',
      count: plural({ one: '{count} server', other: '{count} servers' }),
      errorText: 'Could not load servers.',
      emptyText: 'No servers yet. Add your first one.',
      action: '+ Add server',
      column: {
        providerType: 'Provider type',
        serverType: 'Server type',
        cpu: 'CPU',
        memory: 'Memory',
        disk: 'Disk',
        deployment: 'Deployment',
      },
      assign: {
        action: 'Assign',
        unassign: 'Unassign',
        title: 'Assign deployment',
        noneAvailable: 'No active deployments available in the environment of server {name}.',
        prompt: 'Select a deployment for server {name}:',
        currentVersion: 'current',
        submitting: 'Assigning…',
      },
    },
    add: {
      subtitle: 'choose a server type to provision',
    },
  },
  services: {
    listOverview: {
      title: 'Services',
      subtitle: 'managed service instances',
      count: plural({ one: '{count} managed service', other: '{count} managed services' }),
      errorText: 'Could not load services.',
      emptyText: 'No services yet. Create your first one.',
      action: '+ New service',
    },
    wizard: {
      subtitle: 'Choose a service type',
    },
  },
};

export type Messages = typeof en;
