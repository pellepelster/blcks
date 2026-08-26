import { plural } from './message-format';
import type { Messages } from './messages.en';

/**
 * German catalog. The `: Messages` annotation is what makes a missing or misspelled
 * key fail the build - keep it. Nouns are capitalized; `Server` is invariant in the
 * plural, so both forms are spelled out rather than relying on the `other` fallback.
 *
 * The reader is addressed informally (`du`, `dein`), never with the formal `Sie`.
 * Infrastructure terms stay English - Service, Deployment, Domain, Page, Workspace -
 * matching how German developers talk about them.
 */
export const de: Messages = {
  common: {
    chart: {
      view: 'Ansicht',
      chart: 'Diagramm',
      table: 'Tabelle',
      time: 'Zeit',
      total: 'Gesamt',
    },
    loading: 'Wird geladen…',
    cancel: 'Abbrechen',
    close: 'Schließen',
    yes: 'Ja',
    no: 'Nein',
    actions: 'Aktionen',
    add: 'Hinzufügen',
    remove: 'Entfernen',
    delete: 'Löschen',
    save: 'Speichern',
    saving: 'Wird gespeichert…',
    creating: 'Wird erstellt…',
    select: 'Auswählen…',
    back: 'Zurück',
    continue: 'Weiter',
    checking: 'Wird geprüft…',
    list: {
      errorText: 'Daten konnten nicht geladen werden.',
      emptyText: 'Noch nichts vorhanden.',
    },
    column: {
      name: 'Name',
      status: 'Status',
      health: 'Verfügbarkeit',
      type: 'Typ',
      value: 'Wert',
      created: 'Erstellt',
      updated: 'Aktualisiert',
      version: 'Version',
    },
    pagination: {
      label: 'Seitennavigation',
      previous: 'Zurück',
      next: 'Weiter',
    },
    validation: {
      required: 'Dieses Feld ist erforderlich.',
      invalid: 'Ungültiger Wert.',
    },
    statusValue: {
      ok: 'ok',
      working: 'in Arbeit',
      pending: 'ausstehend',
      error: 'Fehler',
      unknown: 'unbekannt',
      // Takeout-Status
      created: 'eingereiht',
      running: 'läuft',
      finished: 'fertig',
      failed: 'fehlgeschlagen',
      expired: 'abgelaufen',
    },
    // Phrased as availability, to match the Verfügbarkeit column heading.
    healthValue: {
      healthy: 'verfügbar',
      unhealthy: 'nicht verfügbar',
      unknown: 'unbekannt',
      OK: 'OK',
      MISSING: 'fehlt',
      MISMATCH: 'abweichend',
    },
  },
  sideBar: {
    section: 'Navigation',
    home: 'Start',
    services: 'Services',
    pages: 'Pages',
    domains: 'Domains',
    deployments: 'Deployments',
    environments: 'Umgebungen',
    javaSpring: 'Java Spring',
    activityLog: 'Protokoll',
    logout: 'Abmelden',
  },
  landing: {
    register: 'Registrieren',
    registerTitle: 'Konto erstellen',
    registerText:
      'Managed Services ohne das ganze Drumherum - mit einem Menschen, wenn du einen brauchst. Veröffentliche statische Seiten mit einem einzigen hugo deploy, starte verwaltetes PostgreSQL und Keycloak oder bringe eigene Workloads mit - auf deinen eigenen Domains mit automatischem HTTPS. Backups, Monitoring und Updates sind immer inklusive, und deine Daten gehören dir: Exportiere jederzeit alles und geh, wann immer du willst. Erstelle ein kostenloses Konto und bring deinen ersten Service in wenigen Minuten online.',
    login: 'Anmelden',
    loginTitle: 'Willkommen zurück',
    loginText: 'Melde dich an, wenn du bereits ein Konto hast.',
  },
  home: {
    title: 'Workspace',
    subtitle:
      'Dein Workspace auf einen Blick: die Services, die du betreibst, und die Domains, unter denen sie erreichbar sind.',
  },
  register: {
    title: 'Registrieren',
    success: '{name} ({email}) wurde registriert.',
    name: 'Name',
    email: 'E-Mail',
    submit: 'Registrieren',
    submitting: 'Wird gesendet…',
    back: 'Zurück zur Startseite',
    failed: 'Registrierung fehlgeschlagen.',
  },
  activityLog: {
    list: {
      title: 'Protokoll',
      subtitle: 'Verfolge, was sich in diesem Workspace geändert hat, neueste zuerst.',
      errorText: 'Das Protokoll konnte nicht geladen werden.',
      emptyText: 'Noch keine Aktivitäten.',
      column: {
        time: 'Zeit',
        severity: 'Level',
        scope: 'Resource',
        message: 'Log',
      },
    },
  },
  environments: {
    list: {
      title: 'Umgebungen',
      subtitle: 'Die Umgebungen, in die deine Services ausgerollt werden.',
      errorText: 'Umgebungen konnten nicht geladen werden.',
      emptyText: 'Noch keine Umgebungen.',
      column: {
        resourceId: 'Resource ID',
        default: 'Standard',
      },
    },
  },
  deployments: {
    view: {
      subtitle: 'Deployment',
      errorText: 'Das Deployment konnte nicht geladen werden.',
      tab: {
        logs: 'Logs',
      },
      logs: {
        errorText: 'Die Logs konnten nicht geladen werden.',
        emptyText: 'Keine Logzeilen in den letzten 7 Tagen.',
        searchPlaceholder: 'Nachrichten durchsuchen…',
        live: 'Live',
        deploymentOnly: 'Nur dieses Deployment',
        refresh: 'Aktualisieren',
        column: {
          version: 'Version',
          time: 'Zeit',
          level: 'Level',
          message: 'Nachricht',
        },
      },
    },
    list: {
      title: 'Deployments',
      subtitle:
        'Rolle eine Service-Konfiguration in einer Umgebung aus, um sie in Betrieb zu nehmen.',
      errorText: 'Deployments konnten nicht geladen werden.',
      emptyText: 'Noch keine Deployments. Erstelle dein erstes.',
      action: 'Neues Deployment',
      column: {
        service: 'Service',
        version: 'Version',
        environment: 'Umgebung',
      },
    },
    wizard: {
      title: 'Neues Deployment',
      subtitle: 'Einen Service in einer Umgebung bereitstellen',
      errorText: 'Die Deployment-Optionen konnten nicht geladen werden.',
      step: {
        service: 'Service',
        version: 'Version',
        environment: 'Umgebung',
        server: 'Server',
      },
      selectService: 'Service auswählen',
      noServices: 'Keine Services vorhanden. Erstelle zuerst einen Service.',
      selectVersion: 'Version auswählen',
      loadingVersions: 'Versionen werden geladen…',
      noVersions:
        'Für diesen Service sind keine Konfigurationsversionen gespeichert - die aktuelle Konfiguration wird bereitgestellt.',
      selectEnvironment: 'Umgebung auswählen',
      noEnvironments: 'Keine Umgebungen vorhanden.',
      defaultEnvironment: 'Standard',
      selectServerType: 'Servertyp für den neuen Server auswählen',
      noServerTypes: 'Keine Servertypen vorhanden.',
      currentServer:
        'Dieser Service ist in dieser Umgebung bereits bereitgestellt und bleibt auf seinem Server:',
      noServerAssigned: 'Dieses Deployment läuft ohne Server.',
      submit: 'Deployment erstellen',
      failed: 'Deployment konnte nicht erstellt werden.',
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle:
        'Füge eigene Domains hinzu, um Services unter deiner eigenen Adresse verfügbar zu machen.',
      errorText: 'Domains konnten nicht geladen werden.',
      emptyText: 'Noch keine Domains. Füge deine erste hinzu.',
      action: 'Domain hinzufügen',
    },
    listOverview: {
      subtitle: 'Domains',
      count: plural({ one: '{count} Domain', other: '{count} Domains' }),
    },
    view: {
      subtitle: 'Domain',
      errorText: 'Die Domain konnte nicht geladen werden.',
      tab: {
        configuration: 'Konfiguration',
        verify: 'Verifikation',
      },
    },
    add: {
      title: 'Domain hinzufügen',
      label: 'Domainname',
      description:
        'Ein vollständig qualifizierter Domainname, z. B. example.com. Er kann später nicht geändert werden.',
      submit: 'Domain hinzufügen',
      submitting: 'Wird hinzugefügt…',
      invalidFormat: "Muss ein Domainname wie 'example.com' sein.",
      failed: 'Die Domain konnte nicht hinzugefügt werden.',
    },
    configuration: {
      errorText: 'Die Domain konnte nicht geladen werden.',
      immutable: 'Der Domainname ist unveränderlich.',
    },
    verify: {
      errorText: 'Der Verifikationsstand konnte nicht geladen werden.',
      title: 'Verifikation',
      hint: 'Lege diese DNS-Einträge für die Domain an. Die Einträge werden regelmäßig erneut geprüft.',
      found: 'Gefunden',
      copyLabel: 'den Wert des {type}-Eintrags',
    },
  },
  javaSpring: {
    list: {
      title: 'Java Spring',
      subtitle: 'Füge Java-Spring-Services hinzu, um Spring-Anwendungen auf blcks zu betreiben.',
      errorText: 'Java-Spring-Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Java-Spring-Services. Füge deinen ersten hinzu.',
      action: 'Service hinzufügen',
    },
    view: {
      subtitle: 'java-spring',
      edit: 'Bearbeiten',
      history: 'Ältere Version',
      actions: 'Service-Aktionen',
      tab: {
        configuration: 'Konfiguration',
      },
    },
    version: {
      actions: 'Versionsnavigation',
      older: 'Ältere Version',
      newer: 'Neuere Version',
      current: 'Aktuelle Version',
      notFound: 'Diese Version gibt es nicht.',
    },
  },
  pages: {
    list: {
      title: 'Pages',
      subtitle:
        'Füge Pages hinzu, um statische Websites zu veröffentlichen und von blcks ausliefern zu lassen.',
      errorText: 'Pages konnten nicht geladen werden.',
      emptyText: 'Noch keine Pages. Füge deine erste hinzu.',
      action: 'Page hinzufügen',
    },
    view: {
      subtitle: 'Pages',
      edit: 'Bearbeiten',
      tab: {
        configuration: 'Konfiguration',
        publish: 'Veröffentlichen',
        endpoints: 'Endpunkte',
        metrics: 'Metriken',
        exports: 'Exporte',
      },
    },
    endpoints: {
      errorText: 'Die Page konnte nicht geladen werden.',
      servedAt: 'Erreichbar unter',
    },
    exports: {
      description:
        'Exportiere alles, was diese Page veröffentlicht hat, als Zip-Archiv. Die Vorbereitung dauert einen Moment; das Archiv wird nach einigen Tagen gelöscht.',
      action: 'Neuer Export',
      pendingHint: 'Es läuft bereits ein Export.',
      errorText: 'Die Exporte konnten nicht geladen werden.',
      emptyText: 'Noch keine Exporte.',
      column: {
        export: 'Export',
        size: 'Größe',
        expires: 'Läuft ab',
      },
      download: 'Herunterladen',
      createFailed: 'Der Export konnte nicht gestartet werden.',
      downloadFailed: 'Das Archiv konnte nicht heruntergeladen werden.',
      notFinished: 'Der Export ist noch nicht fertig.',
      gone: 'Das Archiv ist abgelaufen und nicht mehr verfügbar.',
      notFound: 'Der Export existiert nicht mehr.',
    },
    metrics: {
      errorText: 'Die Metriken konnten nicht geladen werden.',
      emptyText: 'Keine Requests im gewählten Zeitraum.',
      chartLabel: 'Requests nach HTTP-Statusklasse',
      range: {
        label: 'Zeitraum',
        day: '24 h',
        week: '7 d',
        month: '30 d',
      },
      kpi: {
        totalRequests: 'Requests gesamt',
        errorRate: 'Fehlerquote',
        errorHint: '4xx + 5xx',
        totalBytes: 'Bytes gesamt',
      },
      statusClass: {
        success: '2xx Erfolg',
        redirect: '3xx Weiterleitung',
        clientError: '4xx Client-Fehler',
        serverError: '5xx Server-Fehler',
      },
      requests: {
        title: 'Requests',
      },
      sizes: {
        title: 'Antwortgrößen',
        label: 'Übertragene Bytes',
        chartLabel: 'Übertragene Bytes pro Zeitraum',
      },
      agents: {
        title: 'Clients',
        chartLabel: 'Anfragen nach Client im gewählten Zeitraum',
        emptyText: 'Keine Client-Informationen für den gewählten Zeitraum.',
        historyTitle: 'Clients im Zeitverlauf',
        historyChartLabel: 'Anfragen pro Client-Familie und Zeitraum',
        family: {
          browser: 'Browser',
          ai: 'KI-Crawler',
          search: 'Suchmaschinen',
          seo: 'SEO-Crawler',
          feed: 'Feed-Reader',
          script: 'Skripte und SDKs',
          scanner: 'Scanner und Probes',
          other: 'Unbekannt',
        },
        group: {
          anthropic: 'Anthropic',
          openai: 'OpenAI',
          google: 'Google',
          bing: 'Bing',
          meta: 'Meta',
          amazon: 'Amazon',
          perplexity: 'Perplexity',
          'ai-crawler': 'Anderer KI-Crawler',
          'search-engine': 'Suchmaschine',
          'seo-crawler': 'SEO-Crawler',
          'feed-reader': 'Feed-Reader',
          'security-scanner': 'Security-Scanner',
          exploit: 'Exploit-Versuch',
          sdk: 'Skript oder SDK',
          chrome: 'Chrome',
          firefox: 'Firefox',
          safari: 'Safari',
          edge: 'Edge',
          'other-browser': 'Anderer Browser',
          other: 'Unbekannt',
        },
      },
    },
    publish: {
      errorText: 'Die Page konnte nicht geladen werden.',
      targetHint:
        'Veröffentliche diese Page mit hugo deploy, indem du dieses Deployment-Ziel in deine Site-Konfiguration aufnimmst:',
      commandHint: 'dann mit den S3-Zugangsdaten der Page veröffentlichen:',
      copyTarget: 'das Deployment-Ziel',
      copyCommand: 'den Deploy-Befehl',
    },
  },
  servers: {
    list: {
      title: 'Server',
      subtitle:
        'Füge Server hinzu, um deine Deployments auf Maschinen bei einem Cloud-Anbieter auszuführen.',
      errorText: 'Server konnten nicht geladen werden.',
      emptyText: 'Noch keine Server. Füge deinen ersten hinzu.',
      action: 'Server hinzufügen',
      column: {
        providerType: 'Anbietertyp',
        serverType: 'Servertyp',
        cpu: 'CPU',
        memory: 'Arbeitsspeicher',
        disk: 'Speicher',
        deployment: 'Deployment',
      },
    },
    add: {
      title: 'Server hinzufügen',
      subtitle: 'Servertyp zum Bereitstellen wählen',
      errorText: 'Servertypen konnten nicht geladen werden.',
      emptyText: 'Keine Servertypen verfügbar.',
      modal: {
        title: 'Server erstellen',
        intro: 'Aus diesem Servertyp wird ein neuer Server erstellt:',
        name: 'Name',
        serverType: 'Servertyp',
        provider: 'Anbieter',
        cpu: 'CPU',
        memory: 'Arbeitsspeicher',
        disk: 'Speicher',
      },
      failed: 'Der Server konnte nicht erstellt werden.',
    },
  },
  services: {
    list: {
      title: 'Services',
      subtitle: 'Alles, was du auf blcks betreibst, unabhängig vom Typ.',
      errorText: 'Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstelle deinen ersten.',
      action: 'Neuer Service',
    },
    listOverview: {
      title: 'Services',
      subtitle: 'verwaltete Service-Instanzen',
      count: plural({ one: '{count} verwalteter Service', other: '{count} verwaltete Services' }),
      errorText: 'Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstelle deinen ersten.',
      action: 'Neuer Service',
    },
    wizard: {
      title: 'Service erstellen',
      subtitle: 'Service-Typ wählen',
      errorText: 'Die Service-Konfiguration konnte nicht geladen werden.',
      submit: 'Service erstellen',
      validateFailed: 'Der Schritt konnte nicht geprüft werden.',
      failed: 'Der Service konnte nicht erstellt werden.',
    },
    editor: {
      notFound: 'Service nicht gefunden.',
      back: 'Zurück zur Übersicht',
      failed: 'Der Service konnte nicht aktualisiert werden.',
    },
    view: {
      notFound: 'Service nicht gefunden.',
      artifact: {
        sha256: 'SHA-256',
      },
    },
  },
  dynamicForm: {
    addItem: '{title} hinzufügen',
    noEntries: 'Noch keine Einträge.',
    noItems: 'Noch keine Elemente.',
    removeEntry: 'Eintrag entfernen',
    removeItem: 'Element entfernen',
    artifact: {
      needsService: 'Verfügbar, sobald der Service angelegt ist.',
      empty: 'Noch nichts hochgeladen.',
      loadFailed: 'Die hochgeladenen Dateien konnten nicht geladen werden.',
      upload: 'Datei hochladen',
      uploading: 'Wird hochgeladen…',
      uploadFailed: 'Die Datei konnte nicht hochgeladen werden.',
      generation: 'Version {generation}',
      tooLarge: 'Die Datei ist größer als {size}.',
      wrongType: 'Es können nur {accept}-Dateien hochgeladen werden.',
    },
  },
};
