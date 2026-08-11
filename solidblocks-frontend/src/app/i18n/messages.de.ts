import { plural } from './message-format';
import type { Messages } from './messages.en';

/**
 * German catalog. The `: Messages` annotation is what makes a missing or misspelled
 * key fail the build — keep it. Nouns are capitalized; `Server` is invariant in the
 * plural, so both forms are spelled out rather than relying on the `other` fallback.
 */
export const de: Messages = {
  common: {
    loading: 'Wird geladen…',
    list: {
      errorText: 'Daten konnten nicht geladen werden.',
      emptyText: 'Noch nichts vorhanden.',
    },
  },
  activityLog: {
    list: {
      subtitle: 'Aktivitäten des aktuellen Mandanten',
      count: plural({ one: '{count} Eintrag', other: '{count} Einträge' }),
    },
  },
  deployments: {
    list: {
      subtitle: 'Service-Deployments',
      count: plural({ one: '{count} Deployment', other: '{count} Deployments' }),
    },
    wizard: {
      subtitle: 'Einen Service in einer Umgebung bereitstellen',
    },
  },
  domains: {
    list: {
      subtitle: 'Domains',
      count: plural({ one: '{count} Domain', other: '{count} Domains' }),
    },
    view: {
      subtitle: 'Domain',
    },
  },
  pages: {
    list: {
      subtitle: 'Page-Services',
      count: plural({ one: '{count} Page-Service', other: '{count} Page-Services' }),
    },
    view: {
      subtitle: 'Pages',
    },
  },
  servers: {
    list: {
      subtitle: 'bereitgestellte Server',
      count: plural({ one: '{count} Server', other: '{count} Server' }),
    },
    add: {
      subtitle: 'Servertyp zum Bereitstellen wählen',
    },
  },
  services: {
    listOverview: {
      subtitle: 'verwaltete Service-Instanzen',
      count: plural({ one: '{count} verwalteter Service', other: '{count} verwaltete Services' }),
    },
    wizard: {
      subtitle: 'Service-Typ wählen',
    },
  },
};
