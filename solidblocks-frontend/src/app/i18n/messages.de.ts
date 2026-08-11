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
    cancel: 'Abbrechen',
    close: 'Schließen',
    actions: 'Aktionen',
    list: {
      errorText: 'Daten konnten nicht geladen werden.',
      emptyText: 'Noch nichts vorhanden.',
    },
    column: {
      name: 'Name',
      status: 'Status',
      health: 'Zustand',
      type: 'Typ',
    },
  },
  activityLog: {
    list: {
      title: 'Aktivitätsprotokoll',
      subtitle: 'Aktivitäten des aktuellen Mandanten',
      count: plural({ one: '{count} Eintrag', other: '{count} Einträge' }),
      errorText: 'Das Aktivitätsprotokoll konnte nicht geladen werden.',
      emptyText: 'Noch keine Aktivitäten.',
      column: {
        time: 'Zeit',
        severity: 'Schweregrad',
        scope: 'Bereich',
        message: 'Meldung',
      },
    },
  },
  deployments: {
    list: {
      title: 'Deployments',
      subtitle: 'Service-Deployments',
      count: plural({ one: '{count} Deployment', other: '{count} Deployments' }),
      errorText: 'Deployments konnten nicht geladen werden.',
      emptyText: 'Noch keine Deployments. Erstellen Sie Ihr erstes.',
      action: '+ Neues Deployment',
      column: {
        service: 'Service',
        version: 'Version',
        servers: 'Server',
        environment: 'Umgebung',
      },
    },
    wizard: {
      subtitle: 'Einen Service in einer Umgebung bereitstellen',
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle: 'Domains',
      count: plural({ one: '{count} Domain', other: '{count} Domains' }),
      errorText: 'Domains konnten nicht geladen werden.',
      emptyText: 'Noch keine Domains. Fügen Sie Ihre erste hinzu.',
      action: '+ Domain hinzufügen',
    },
    view: {
      subtitle: 'Domain',
    },
  },
  pages: {
    list: {
      title: 'Pages',
      subtitle: 'Page-Services',
      count: plural({ one: '{count} Page-Service', other: '{count} Page-Services' }),
      errorText: 'Pages konnten nicht geladen werden.',
      emptyText: 'Noch keine Pages. Fügen Sie Ihre erste hinzu.',
      action: '+ Page hinzufügen',
    },
    view: {
      subtitle: 'Pages',
    },
  },
  servers: {
    list: {
      title: 'Server',
      subtitle: 'bereitgestellte Server',
      count: plural({ one: '{count} Server', other: '{count} Server' }),
      errorText: 'Server konnten nicht geladen werden.',
      emptyText: 'Noch keine Server. Fügen Sie Ihren ersten hinzu.',
      action: '+ Server hinzufügen',
      column: {
        providerType: 'Anbietertyp',
        serverType: 'Servertyp',
        cpu: 'CPU',
        memory: 'Arbeitsspeicher',
        disk: 'Speicher',
        deployment: 'Deployment',
      },
      assign: {
        action: 'Zuweisen',
        unassign: 'Zuweisung aufheben',
        title: 'Deployment zuweisen',
        noneAvailable: 'Keine aktiven Deployments in der Umgebung von Server {name} verfügbar.',
        prompt: 'Wählen Sie ein Deployment für Server {name}:',
        currentVersion: 'aktuell',
        submitting: 'Wird zugewiesen…',
      },
    },
    add: {
      subtitle: 'Servertyp zum Bereitstellen wählen',
    },
  },
  services: {
    listOverview: {
      title: 'Services',
      subtitle: 'verwaltete Service-Instanzen',
      count: plural({ one: '{count} verwalteter Service', other: '{count} verwaltete Services' }),
      errorText: 'Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstellen Sie Ihren ersten.',
      action: '+ Neuer Service',
    },
    wizard: {
      subtitle: 'Service-Typ wählen',
    },
  },
};
