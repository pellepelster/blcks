import { plural } from './message-format';
import type { Messages } from './messages.en';

/**
 * The German catalog. The `: Messages` annotation makes a missing or misspelled key fail the build,
 * so keep it. Nouns are capitalized, and `Server` is invariant in the plural, so both forms are
 * spelled out rather than left to the `other` fallback.
 *
 * The reader is addressed formally (`Sie`, `Ihr`), never with `du`. Infrastructure terms stay
 * English - Service, Deployment, Domain, Page. The tenant's own account is `Konto`.
 */
export const de: Messages = {
  common: {
    loading: 'Wird geladen…',
    cancel: 'Abbrechen',
    close: 'Schließen',
    yes: 'Ja',
    no: 'Nein',
    add: 'Hinzufügen',
    remove: 'Entfernen',
    delete: 'Löschen',
    save: 'Speichern',
    saving: 'Wird gespeichert…',
    creating: 'Wird erstellt…',
    select: 'Auswählen…',
    back: 'Zurück',
    continue: 'Weiter',
    refresh: 'Aktualisieren',
    checking: 'Wird geprüft…',
    list: {
      errorText: 'Daten konnten nicht geladen werden.',
      emptyText: 'Noch nichts vorhanden.',
    },
    column: {
      name: 'Name',
      status: 'Status',
      provisionerStatus: 'Provisioner-Status',
      health: 'Verfügbarkeit',
      type: 'Typ',
      value: 'Wert',
      created: 'Erstellt',
      updated: 'Aktualisiert',
      version: 'Version',
      environment: 'Umgebung',
      environments: 'Umgebungen',
    },
    deployedIn: 'Ausgerollt in',
    notDeployed: 'Noch nirgends ausgerollt.',
    pagination: {
      label: 'Seitennavigation',
      previous: 'Zurück',
      next: 'Weiter',
    },
    validation: {
      required: 'Dieses Feld ist erforderlich.',
      invalid: 'Ungültiger Wert.',
      tooShort: 'Mindestens {min} Zeichen.',
      tooLong: 'Höchstens {max} Zeichen.',
      tooSmall: 'Mindestens {min}.',
      tooLarge: 'Höchstens {max}.',
    },
    copyButton: {
      copy: 'Kopieren',
      copied: 'Kopiert',
      select: 'Auswählen',
      copyLabel: '{label} kopieren',
      selectLabel: '{label} auswählen',
    },
    secret: {
      show: 'Anzeigen',
      hide: 'Verbergen',
      showLabel: '{label} anzeigen',
      hideLabel: '{label} verbergen',
    },
    statusValue: {
      ok: 'ok',
      idle: 'ruhend',
      working: 'in Arbeit',
      pending: 'ausstehend',
      // Nur ein Deployment kennt `waiting`, und es wartet immer auf seinen Server.
      waiting: 'wartet auf Server',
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
    serviceTitle: '{type}-Service {name} Version {version}',
    serviceListTitle: '{type}-Services',
    serviceType: {
      'java-spring': 'Java Spring',
      'postgresql-standalone': 'PostgreSQL',
      pages: 'Pages',
    },
    healthValue: {
      healthy: 'verfügbar',
      not_checked: 'nicht geprüft',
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
    servers: 'Server',
    environments: 'Umgebungen',
    javaSpring: 'Java Spring',
    postgresql: 'PostgreSQL',
    activityLog: 'Protokoll',
    cli: 'CLI',
    logout: 'Abmelden',
  },
  landing: {
    register: 'Registrieren',
    registerTitle: 'Konto erstellen',
    registerText:
      'Managed Services ohne das ganze Drumherum - mit einem Menschen, wenn Sie einen brauchen. Veröffentlichen Sie statische Seiten mit einem einzigen hugo deploy, starten Sie verwaltete PostgreSQL-Datenbanken oder bringen Sie eigene Workloads mit - auf Ihren eigenen Domains mit automatischem HTTPS. Backups, Monitoring und Updates sind immer inklusive, und Ihre Daten gehören Ihnen: Exportieren Sie jederzeit alles und gehen Sie, wann immer Sie wollen. Erstellen Sie ein kostenloses Konto und bringen Sie Ihren ersten Service in wenigen Minuten online.',
    login: 'Anmelden',
    loginTitle: 'Willkommen zurück',
    loginText: 'Melden Sie sich an, wenn Sie bereits ein Konto haben.',
  },
  home: {
    title: 'Konto',
    tenantTitle: 'Konto {name}',
    subtitle:
      'Beginnen Sie mit einem Service, der beschreibt, was Sie laufen lassen wollen. Legen Sie eine Umgebung an, in der es läuft. Ein Deployment bringt dann eine Version dieses Services in die Umgebung und hält sie in Betrieb.',
  },
  register: {
    title: 'Registrieren',
    success:
      '{name} ({email}) wurde registriert. Folgen Sie dem Link in der E-Mail, um Ihr Passwort zu setzen.',
    mailPending:
      '{name} ({email}) wurde registriert, aber die E-Mail mit dem Aktivierungslink konnte nicht gesendet werden. Fordern Sie die E-Mail unten erneut an.',
    noMail: 'Keine E-Mail bekommen? Fordern Sie sie erneut an:',
    resend: 'E-Mail erneut senden',
    resending: 'Wird gesendet…',
    resent: 'Wenn die Adresse darauf wartet, ist der Aktivierungslink unterwegs.',
    resendFailed: 'Die E-Mail konnte nicht angefordert werden.',
    name: 'Name',
    nameHint: 'Der Name bestimmt die Adresse aller Services, die keine eigene Domain verwenden:',
    email: 'E-Mail',
    submit: 'Registrieren',
    submitting: 'Wird gesendet…',
    back: 'Zurück zur Startseite',
    failed: 'Registrierung fehlgeschlagen.',
  },
  activityLog: {
    list: {
      title: 'Protokoll',
      subtitle:
        'Alles, was in diesem Konto passiert ist, neueste zuerst. Prüfen Sie hier, was ein Deployment getan hat oder wann etwas schiefging.',
      errorText: 'Das Protokoll konnte nicht geladen werden.',
      emptyText: 'Noch keine Aktivitäten.',
      column: {
        time: 'Zeit',
        severity: 'Level',
        scope: 'Resource',
        message: 'Log',
      },
    },
    severity: {
      info: 'Info',
      warning: 'Warnung',
      error: 'Fehler',
    },
    service: {
      subtitle:
        'Was sich an diesem Service und an jedem seiner Deployments geändert hat, neueste zuerst.',
      allEnvironments: 'alle',
    },
    deployment: {
      subtitle: 'Was sich an diesem Deployment geändert hat, neueste zuerst.',
    },
    server: {
      subtitle: 'Was sich an diesem Server geändert hat, neueste zuerst.',
    },
  },
  cli: {
    title: 'CLI',
    subtitle: 'das Kommandozeilenwerkzeug, das Ihre Maschine mit einem laufenden Service verbindet',
    intro:
      'Die CLI öffnet einen Port auf Ihrer Maschine und schickt, was dort ankommt, durch einen Tunnel zu der Maschine, auf der der Service läuft. Laden Sie die Datei für Ihre Maschine herunter, installieren Sie sie und melden Sie sich damit an.',
    archLabel: 'Architektur',
    platformLabel: 'Betriebssystem',
    downloadHint: 'Laden Sie die Datei für Ihre Maschine herunter:',
    downloadLabel: '{file} herunterladen',
    installHint: 'Dann installieren Sie die Datei:',
    copyInstall: 'die Installationsbefehle',
    windowsPathHint:
      'Nehmen Sie dieses Verzeichnis in Ihren PATH auf und öffnen Sie ein neues Terminal.',
    platforms: {
      linux: 'Linux',
      macos: 'macOS',
      windows: 'Windows',
    },
  },
  environments: {
    listOverview: {
      title: 'Umgebungen',
      subtitle: 'Umgebungen, in die Ihre Services ausgerollt werden können',
      count: plural({ one: '{count} Umgebung', other: '{count} Umgebungen' }),
      errorText: 'Umgebungen konnten nicht geladen werden.',
      emptyText: 'Noch keine Umgebungen.',
      action: 'Umgebung hinzufügen',
    },
    list: {
      title: 'Umgebungen',
      subtitle:
        'In einer Umgebung laufen Ihre Services. Beginnen Sie mit einer, zum Beispiel default, und legen Sie eine weitere wie staging an, wenn Sie Änderungen nebenher ausprobieren wollen. Jede Umgebung hat ihre eigenen Server, Backups, Secrets und Logs.',
      action: 'Umgebung anlegen',
      errorText: 'Umgebungen konnten nicht geladen werden.',
      emptyText: 'Noch keine Umgebungen.',
      column: {
        resourceId: 'Resource ID',
      },
    },
    add: {
      title: 'Umgebung anlegen',
      label: 'Name der Umgebung',
      description:
        'Kleinbuchstaben, Ziffern und Bindestriche, beginnend mit einem Buchstaben. Der Name kann später nicht mehr geändert werden.',
      submit: 'Umgebung anlegen',
      submitting: 'Wird angelegt…',
      invalidFormat:
        'Muss mit einem Buchstaben beginnen und darf nur Kleinbuchstaben, Ziffern und Bindestriche enthalten.',
      failed: 'Die Umgebung konnte nicht angelegt werden.',
    },
    view: {
      subtitle:
        'Eine Umgebung mit eigenen Servern, Backups, Secrets und Logs. Unten sehen Sie, was in sie ausgerollt ist und auf welchen Servern es läuft.',
      errorText: 'Die Umgebung konnte nicht geladen werden.',
      tab: {
        activeDeployments: 'Aktive Deployments',
      },
      activeDeployments: {
        description:
          'Die Maschinen dieser Umgebung und die Services, die auf ihnen laufen. Eine Maschine ' +
          'ohne Service bleibt in der Liste, denn sie gehört weiter zur Umgebung.',
        errorText: 'Was in der Umgebung läuft, konnte nicht geladen werden.',
        emptyText:
          'In dieser Umgebung läuft noch nichts. Das erste Deployment eines Services bringt einen Server mit.',
        noDeployments: 'Nichts ausgerollt',
        withoutServer: 'Ohne Server',
        withoutServerHint:
          'Diese Services werden über den blcks-Ingress ausgeliefert und laufen auf keiner eigenen Maschine.',
        column: {
          server: 'Server',
        },
      },
    },
  },
  deployments: {
    delete: {
      action: 'Löschen…',
      title: '{service} aus {environment} löschen',
      intro:
        'Das löscht den Service aus der Umgebung und zerstört die Maschine, auf der er läuft. Das Löschen läuft im Hintergrund; das Deployment wird bis dahin als „wird gelöscht“ angezeigt.',
      data: 'Die Daten, die der Service in dieser Umgebung hält, werden mit gelöscht. Exportieren Sie die Daten vorher, wenn Sie sie behalten wollen.',
      submit: 'Löschen',
      submitting: 'Wird gelöscht…',
      failed: 'Konnte nicht löschen.',
      deleting: 'wird gelöscht',
      deleted: 'gelöscht',
    },
    view: {
      subtitle:
        'Eine Version eines Services, die in einer Umgebung läuft. Diese Seite zeigt, wie es ihr geht und auf welcher Maschine sie läuft.',
      errorText: 'Das Deployment konnte nicht geladen werden.',
      tab: {
        logs: 'Logs',
        metrics: 'Metriken',
        endpoints: 'Endpunkte',
        exports: 'Exporte',
        activityLog: 'Aktivitätsprotokoll',
      },
      exports: {
        description:
          'Exportieren Sie die Daten dieses Deployments als ZIP-Archiv. Die Vorbereitung dauert eine Weile; das Archiv wird nach einigen Tagen gelöscht.',
      },
      logs: {
        errorText: 'Die Logs konnten nicht geladen werden.',
        emptyText: 'Keine Logzeilen in den letzten 7 Tagen.',
        searchPlaceholder: 'Nachrichten durchsuchen…',
        live: 'Live',
        deploymentOnly: 'Nur dieses Deployment',
        column: {
          version: 'Version',
          time: 'Zeit',
          level: 'Level',
          message: 'Nachricht',
        },
      },
    },
    listOverview: {
      title: 'Deployments',
      subtitle: 'Ihre Services, wie sie gerade laufen, eine Version je Umgebung',
      count: plural({ one: '{count} Deployment', other: '{count} Deployments' }),
      errorText: 'Deployments konnten nicht geladen werden.',
      emptyText: 'Noch keine Deployments. Erstellen Sie Ihr erstes.',
      action: 'Neues Deployment',
    },
    list: {
      title: 'Deployments',
      subtitle:
        'Das läuft gerade. Ein Deployment ist ein Rollout eines Services in eine Umgebung. Es hält die Konfigurationsversion, die Sie ausgerollt haben, und legt die Maschine an, auf der sie läuft. Rollen Sie eine neuere Version desselben Services aus, um es zu ersetzen.',
      errorText: 'Deployments konnten nicht geladen werden.',
      emptyText: 'Noch keine Deployments. Erstellen Sie Ihr erstes.',
      action: 'Neues Deployment',
      column: {
        service: 'Service',
        version: 'Version',
        environment: 'Umgebung',
      },
    },
    wizard: {
      title: 'Neues Deployment',
      subtitle: 'Wählen Sie einen Service und eine Umgebung, und blcks rollt ihn für Sie aus.',
      errorText: 'Die Deployment-Optionen konnten nicht geladen werden.',
      step: {
        service: 'Service',
        version: 'Version',
        environment: 'Umgebung',
        server: 'Server',
      },
      selectService: 'Service auswählen',
      noServices: 'Keine Services vorhanden. Erstellen Sie zuerst einen Service.',
      selectVersion: 'Version auswählen',
      loadingVersions: 'Versionen werden geladen…',
      versionsErrorText: 'Die Versionen dieses Services konnten nicht geladen werden.',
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
        'Hier verbinden Sie Ihre eigenen Domains. Fügen Sie eine Domain hinzu und richten Sie sie auf einen Service in einer Umgebung.',
      errorText: 'Domains konnten nicht geladen werden.',
      emptyText: 'Noch keine Domains. Fügen Sie Ihre erste hinzu.',
      action: 'Domain hinzufügen',
    },
    listOverview: {
      subtitle: 'Ihre eigenen Adressen für Ihre Services',
      count: plural({ one: '{count} Domain', other: '{count} Domains' }),
    },
    view: {
      actions: 'Domain-Aktionen',
      subtitle:
        'Diese Domain verweist auf einen Service in einer Umgebung. Hier sehen Sie, was sie ausliefert und ob die Adresse richtig eingerichtet ist.',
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
    delete: {
      action: 'Löschen…',
      title: '{domain} löschen',
      intro:
        'Das entfernt die Domain aus Ihrem Konto. Dienste bleiben unverändert, aber unter dieser Adresse wird nichts mehr ausgeliefert.',
      name: 'Der Name wird wieder frei, und danach kann ihn jeder registrieren. Fügen Sie ihn erneut hinzu, um ihn zurückzubekommen, sofern er noch frei ist.',
      submit: 'Löschen',
      submitting: 'Wird gelöscht…',
      failed: 'Die Domain konnte nicht gelöscht werden.',
    },
    configuration: {
      errorText: 'Die Domain konnte nicht geladen werden.',
      immutable: 'Der Domainname ist unveränderlich.',
    },
    verify: {
      errorText: 'Der Verifikationsstand konnte nicht geladen werden.',
      title: 'Verifikation',
      hint: 'Legen Sie diese DNS-Einträge für die Domain an. Die Einträge werden regelmäßig erneut geprüft.',
      found: 'Gefunden',
      copyLabel: 'den Wert des {type}-Eintrags',
    },
  },
  javaSpring: {
    list: {
      title: 'Java Spring',
      subtitle:
        'Fügen Sie Java-Spring-Services hinzu und rollen Sie sie in eine Umgebung aus. blcks bringt die Maschine mit und hält die Anwendung am Laufen.',
      errorText: 'Java-Spring-Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Java-Spring-Services. Fügen Sie Ihren ersten hinzu.',
      action: 'Service hinzufügen',
    },
    view: {
      errorText: 'Der Java-Spring-Service konnte nicht geladen werden.',
    },
    endpoints: {
      errorText: 'Die Endpunkte konnten nicht geladen werden.',
      servedAt: 'Erreichbar unter',
      noAddressText:
        'Noch keine Adresse. Machen Sie einen Port auf dem Konfigurations-Tab öffentlich.',
      notDeployedText: 'Dieser Service ist nirgends deployt, es gibt also keine Adresse.',
    },
    exports: {
      description:
        'Exportieren Sie, was dieser Service hält, als Zip-Archiv. Die Vorbereitung dauert einen Moment; das Archiv wird nach einigen Tagen gelöscht.',
    },
    version: {
      actions: 'Versionsnavigation',
      older: 'Ältere Version',
      newer: 'Neuere Version',
      current: 'Aktuelle Version',
      notFound: 'Diese Version gibt es nicht.',
      errorText: 'Die Versionshistorie konnte nicht geladen werden.',
    },
  },
  postgresql: {
    list: {
      title: 'PostgreSQL',
      subtitle:
        'Ihre PostgreSQL-Services. Fügen Sie einen hinzu, um eine verwaltete Datenbank zu bekommen, und rollen Sie ihn dann in eine Umgebung aus. blcks kümmert sich um den Server, die Backups und die Updates.',
      errorText: 'PostgreSQL-Services konnten nicht geladen werden.',
      emptyText: 'Noch keine PostgreSQL-Services. Fügen Sie Ihren ersten hinzu.',
      action: 'Service hinzufügen',
      column: {
        version: 'Version',
      },
    },
    view: {
      errorText: 'Der PostgreSQL-Service konnte nicht geladen werden.',
    },
    exports: {
      description:
        'Exportieren Sie jede Datenbank dieser Instanz als Zip-Archiv mit Dumps. Die Vorbereitung dauert einen Moment; das Archiv wird nach einigen Tagen gelöscht.',
    },
    backups: {
      description: 'Was die Instanz in ihrem Backup-Repository hat.',
      errorText: 'Die Backups konnten nicht gelesen werden.',
      notDeployed: 'Dieser Service ist hier nicht deployt, es gibt also kein Repository zu lesen.',
      notDeployedAnywhere:
        'Dieser Service ist nirgends deployt, es gibt also kein Repository zu lesen.',
      emptyText: 'Noch kein Backup. Das erste wird kurz nach dem Deployment der Instanz erstellt.',
      deploying:
        'Diese Instanz wird gerade deployt. Ihr erstes Backup wird am Ende des Rollouts erstellt.',
      repositoryProblem:
        'Das Backup-Repository dieser Instanz kann nicht gelesen werden. Bitten Sie einen Operator darum, es zu prüfen.',
      running: 'ein Backup läuft',
      failed: 'fehlgeschlagen',
      recoveryWindow: plural({
        one: 'Backups werden {count} Tag lang aufbewahrt. Eine neue Instanz erreicht das, sobald ihre Backups sich ansammeln.',
        other:
          'Backups werden {count} Tage lang aufbewahrt. Eine neue Instanz erreicht das, sobald ihre Backups sich ansammeln.',
      }),
      type: { full: 'vollständig', diff: 'differenziell', incr: 'inkrementell' },
      column: {
        label: 'Backup',
        type: 'Typ',
        started: 'Start',
        finished: 'Ende',
        size: 'Datenbank',
        repository: 'Gespeichert',
      },
    },
    endpoints: {
      errorText: 'Die Endpunkte konnten nicht geladen werden.',
      host: 'Host',
      port: 'Port',
      database: 'Datenbank',
      user: 'Benutzer',
      password: 'Passwort',
      jdbc: 'JDBC-URL',
      copyPassword: 'das Passwort',
      copyJdbc: 'die JDBC-URL',
      way: { general: 'Allgemein' },
      describeGeneral: 'Verbinden Sie sich als Superuser mit der Datenbank „{database}“.',
      describeDatabase: 'Verbinden Sie sich als Admin-Benutzer mit der Datenbank „{database}“.',
      notDeployed: 'Die Instanz bekommt eine Adresse, sobald der Service deployt ist.',
      noHost: 'Die Maschine in dieser Umgebung hat noch keine Adresse gemeldet.',
    },
  },
  pages: {
    list: {
      title: 'Pages',
      subtitle:
        'Ihre Pages. Fügen Sie eine Page hinzu, um eine statische Website zu veröffentlichen, laden Sie Ihre Website hoch, und blcks liefert sie mit HTTPS aus. Verbinden Sie eine Ihrer Domains, um sie unter Ihrer eigenen Adresse auszuliefern.',
      errorText: 'Pages konnten nicht geladen werden.',
      emptyText: 'Noch keine Pages. Fügen Sie Ihre erste hinzu.',
      action: 'Page hinzufügen',
    },
    view: {
      errorText: 'Die Page konnte nicht geladen werden.',
    },
    endpoints: {
      errorText: 'Die Page konnte nicht geladen werden.',
      servedAt: 'Erreichbar unter',
      notDeployedText:
        'Hier ist noch nichts ausgerollt, die Adresse antwortet also mit einer Wartungsseite.',
      noAddressText:
        'Noch keine Adresse. Verbinden Sie auf dem Tab Konfiguration eine Domain mit dieser Umgebung.',
      emptyText: 'Diese Page hat keine Umgebungen.',
      notDeployed:
        'Diese Page ist nirgends ausgerollt, es liefert sie also noch keine Adresse aus.',
    },
    exports: {
      description:
        'Exportieren Sie alles, was diese Page veröffentlicht hat, als Zip-Archiv. Die Vorbereitung dauert einen Moment; das Archiv wird nach einigen Tagen gelöscht.',
    },
    metrics: {
      errorText: 'Die Metriken konnten nicht geladen werden.',
      notDeployed:
        'Diese Page ist nirgends ausgerollt, es wurde also nichts ausgeliefert und es gibt nichts zu zählen.',
      emptyText: 'Keine Requests im gewählten Zeitraum.',
      chartLabel: 'Requests nach HTTP-Statusklasse',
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
        'Veröffentlichen Sie diese Page mit hugo deploy, indem Sie dieses Deployment-Ziel in Ihre Site-Konfiguration aufnehmen:',
      commandHint: 'dann mit den S3-Zugangsdaten der Page veröffentlichen:',
      copyTarget: 'das Deployment-Ziel',
      copyCommand: 'den Deploy-Befehl',
      notDeployed:
        'Deployen Sie die Page zuerst in diese Umgebung. Die Publish-Keys entstehen mit dem ersten Deployment.',
      notDeployedAnywhere:
        'Diese Page ist nirgends ausgerollt, es gibt also noch nichts, wohin veröffentlicht werden kann. Deployen Sie sie zuerst in eine Umgebung.',
    },
  },
  servers: {
    listOverview: {
      title: 'Server',
      subtitle: 'die Maschinen, die für Ihre Deployments angelegt wurden',
      count: plural({ one: '{count} Server', other: '{count} Server' }),
      errorText: 'Server konnten nicht geladen werden.',
      emptyText: 'Noch keine Server. Das erste Deployment eines Services legt einen an.',
    },
    list: {
      title: 'Server',
      subtitle:
        'Das sind die Maschinen, auf denen Ihre Deployments laufen. Das erste Deployment in eine Umgebung bringt seinen Server mit. Öffnen Sie einen Server, um zu sehen, was darauf läuft und wie es ihm geht.',
      errorText: 'Server konnten nicht geladen werden.',
      emptyText: 'Noch keine Server. Das erste Deployment eines Services legt einen an.',
      column: {
        providerType: 'Anbietertyp',
        serverType: 'Servertyp',
        cpu: 'CPU',
        memory: 'Arbeitsspeicher',
        disk: 'Speicher',
        deployment: 'Deployment',
      },
    },
    view: {
      subtitle:
        'Die Maschine, auf der ein Deployment läuft. Hier sehen Sie ihren Status und was sich auf ihr geändert hat.',
      errorText: 'Der Server konnte nicht geladen werden.',
      tab: {
        sbom: 'SBOM',
        activityLog: 'Protokoll',
      },
      sbom: {
        description:
          'Die Software, die auf dieser Maschine installiert ist, so wie ihr neuester Scan sie ' +
          'meldet. Suchen Sie nach Paketname, Version oder Package-URL.',
        searchPlaceholder: 'Pakete durchsuchen',
        errorText: 'Die Pakete konnten nicht geladen werden.',
        emptyText: 'Noch keine Pakete. Die Maschine hat bisher keinen Scan gemeldet.',
        emptySearchText: 'Kein Paket passt zu Ihrer Suche.',
        scanned: 'Gescannt',
        column: {
          name: 'Paket',
          version: 'Version',
        },
      },
    },
  },
  services: {
    connect: {
      description:
        'Erreichen Sie diesen Service von Ihrem eigenen Rechner mit der blcks CLI. Sie öffnet einen ' +
        'lokalen Port und schickt, was sie empfängt, durch einen Tunnel an die Maschine des Services.',
      errorText: 'Die Verbindungsdaten konnten nicht geladen werden.',
      command: 'Das hier ausführen',
      copyCommand: 'den Connect-Befehl',
      notConnectable:
        'Dieser Service-Typ wird über den blcks-Ingress ausgeliefert und läuft auf keiner eigenen ' +
        'Maschine. Es gibt nichts, wohin ein Tunnel führen könnte.',
      notDeployed: 'Deployen Sie den Service zuerst. Vorher gibt es keine Maschine zu erreichen.',
      ports: {
        title: 'Ports',
        one: 'Dieser Service exportiert einen Port, und die CLI nimmt ihn.',
        several: 'Dieser Service exportiert mehrere Ports. Wählen Sie einen mit --port aus.',
        column: {
          name: 'Name',
          port: 'Port',
          description: 'Beschreibung',
        },
      },
      devices: {
        title: 'Geräte',
        description:
          'Die Rechner, die Ihre Services erreichen dürfen. Ein Rechner meldet sich beim ersten ' +
          'Verbinden selbst an, mit einem Schlüssel, den er erzeugt und behält.',
        errorText: 'Die Geräte konnten nicht geladen werden.',
        emptyText: 'Noch keine Geräte. Das erste `blcks connect` meldet den Rechner an.',
        remove: 'Entfernen',
        removeFailed: 'Das Gerät konnte nicht entfernt werden.',
        removeHint:
          'Ein entferntes Gerät kann sich nicht mehr verbinden, sobald jede Maschine abgeglichen wurde.',
        column: {
          device: 'Gerät',
          address: 'Adresse',
          lastSeen: 'Zuletzt benutzt',
        },
      },
    },
    list: {
      title: 'Services',
      subtitle:
        'Ein Service beschreibt, was Sie betreiben wollen: eine Anwendung, eine statische Website oder eine Datenbank. Er hat noch keine eigene Maschine und keine eigene Adresse. Legen Sie hier einen Service an und rollen Sie ihn dann in eine Umgebung aus, um ihn online zu bringen.',
      errorText: 'Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstellen Sie Ihren ersten.',
      action: 'Neuer Service',
    },
    listOverview: {
      title: 'Services',
      subtitle: 'was Sie betreiben: Anwendungen, statische Websites und Datenbanken',
      count: plural({ one: '{count} verwalteter Service', other: '{count} verwaltete Services' }),
      errorText: 'Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstellen Sie Ihren ersten.',
      action: 'Neuer Service',
    },
    wizard: {
      title: 'Neuen Service erstellen',
      subtitle:
        'Wählen Sie, welchen Service-Typ Sie erstellen wollen. Die Details ergänzen Sie im nächsten Schritt.',
      errorText: 'Die Service-Konfiguration konnte nicht geladen werden.',
      submit: 'Service erstellen',
      validateFailed: 'Der Schritt konnte nicht geprüft werden.',
      failed: 'Der Service konnte nicht erstellt werden.',
    },
    configuration: {
      pages: {
        create: { description: 'Statische Websites auf Ihren eigenen Domains' },
        steps: { general: { title: 'Allgemein' } },
        containers: { general: { title: 'Allgemein' } },
        options: {
          domains: {
            title: 'Domains',
            description:
              'Eigene Domains, die diese Page ausliefern, und die Umgebung, in der jede ausgeliefert wird.',
          },
        },
      },
      'java-spring': {
        create: { description: 'Ihre JVM-Workloads, zugeschnitten auf Spring-Boot-Anwendungen.' },
        steps: { general: { title: 'Allgemein' } },
        containers: {
          general: { title: 'Allgemein' },
          network: { title: 'Ports' },
          observability: { title: 'Beobachtbarkeit' },
          environment: { title: 'Umgebung' },
          links: { title: 'Verknüpfungen' },
        },
        options: {
          artifact: {
            title: 'Anwendungsarchiv',
            description:
              'Das Jar oder die Distribution, die dieser Service ausführt. Ein Upload behält die vorherige Version, damit ein Deployment darauf bleiben kann.',
          },
          ports: {
            title: 'Ports',
            description:
              'Der Port, auf dem die Anwendung lauscht. Ein Service deklariert vorerst genau einen; die Liste ist für Services gedacht, die auf mehreren lauschen.',
          },
          'ports.port': { title: 'Port' },
          'ports.protocol': { title: 'Protokoll' },
          'ports.public': {
            title: 'Öffentlich',
            description:
              'Diesen Port unter dem Namen des Service nach außen anbieten. Ein Service hat einen öffentlichen Port oder keinen, und nur ein HTTP-Port kann es sein.',
          },
          structuredLogging: {
            title: 'Strukturiertes Logging aktivieren',
            description:
              'Das Anwendungslog als ECS-JSON statt als Text schreiben, damit der Log-Speicher Level, Logger und Stacktrace als eigene Felder behält.',
          },
          metrics: {
            title: 'JVM-Metriken',
            description:
              'Exportiert, was die Java Virtual Machine tut - Heap, Garbage Collection, Threads und Klassen - damit der Metriken-Tab es zeichnen kann. Der Exporter läuft in der Anwendung und antwortet nur auf der Maschine selbst, wo allein der Shipper ihn liest.',
            choices: { jmx_exporter: 'Prometheus JMX Exporter' },
          },
          environment: {
            title: 'Umgebungsvariablen',
            description:
              'Variablen, mit denen die Anwendung startet, etwa SPRING_PROFILES_ACTIVE. Namen, die mit BLCKS_ beginnen, setzen die Verknüpfungen, JAVA_TOOL_OPTIONS setzen die JVM-Metriken.',
            keyLabel: 'Name',
            valueLabel: 'Wert',
          },
          links: {
            title: 'Verknüpfungen',
            description:
              'Services, deren Verbindungsdaten diese Anwendung als Umgebungsvariablen erhält.',
          },
        },
      },
      'postgresql-standalone': {
        create: { description: 'Verwaltete PostgreSQL-Datenbanken, Backups inklusive' },
        steps: {
          general: { title: 'Allgemein' },
          instance: {
            title: 'Instanz',
            description: 'Anfangskonfiguration der PostgreSQL-Instanz',
          },
        },
        containers: {
          general: { title: 'Allgemein' },
          contents: {
            title: 'Datenbanken',
            description: 'Was die Instanz enthält und wer sie nutzen darf.',
          },
          backups: {
            title: 'Backups',
            description:
              'Die Instanz wird ungefragt in verschlüsselten Objektspeicher gesichert. So lange werden diese Backups aufbewahrt.',
          },
        },
        options: {
          version: { title: 'Version', description: 'Die PostgreSQL-Hauptversion.' },
          databases: {
            title: 'Datenbanken',
            description:
              'Die Datenbanken dieser Instanz. Jede Datenbank gehört einer Rolle mit demselben Namen. Eine hier entfernte Datenbank bleibt auf der Instanz bestehen.',
          },
          'databases.users': {
            title: 'Benutzer',
            description:
              'Die Benutzer, die diese Datenbank erreichen dürfen. Ein hier entfernter Benutzer behält seine Rechte, bis sie auf der Instanz entzogen werden.',
          },
          'databases.users.admin': {
            title: 'Admin',
            description: 'Darf Tabellen anlegen und löschen sowie alle lesen und schreiben.',
          },
          'databases.users.read': { title: 'Lesen', description: 'Darf alle Tabellen lesen.' },
          'databases.users.write': {
            title: 'Schreiben',
            description: 'Darf Zeilen einfügen, ändern und löschen.',
          },
          backupRetentionDays: {
            title: 'Wiederherstellungsfenster (Tage)',
            description:
              'Wie weit eine Wiederherstellung dieser Instanz zurückreichen kann. Backups außerhalb des Fensters werden beim nächsten Rollout gelöscht, und ein vergrößertes Fenster gilt nicht sofort: Das Repository erreicht es mit jedem wöchentlichen Backup ein Stück weiter.',
          },
        },
      },
    },
    editor: {
      errorText: 'Der Service konnte nicht geladen werden.',
      notFound: 'Service nicht gefunden.',
      back: 'Zurück zur Übersicht',
      failed: 'Der Service konnte nicht aktualisiert werden.',
    },
    exports: {
      action: 'Neuer Export',
      fromEnvironment: 'Aus Umgebung',
      pendingHint: 'Es läuft bereits ein Export.',
      errorText: 'Die Exporte konnten nicht geladen werden.',
      emptyText: 'Noch keine Exporte.',
      column: {
        export: 'Export',
        size: 'Größe',
        expires: 'Läuft ab',
      },
      notDeployed:
        'Dieser Service ist nirgends ausgerollt, es gibt also noch nichts zu exportieren.',
      download: 'Herunterladen',
      createFailed: 'Der Export konnte nicht gestartet werden.',
      downloadFailed: 'Das Archiv konnte nicht heruntergeladen werden.',
      notFinished: 'Der Export ist noch nicht fertig.',
      gone: 'Das Archiv ist abgelaufen und nicht mehr verfügbar.',
      notFound: 'Der Export existiert nicht mehr.',
    },
    logs: {
      environment: 'Umgebung',
      notDeployed:
        'Dieser Service ist nirgends ausgerollt, es gibt also noch kein Protokoll und keine Metriken.',
    },
    metrics: {
      window: 'Zeitraum',
      windows: {
        '15m': '15 Minuten',
        '1h': '1 Stunde',
        '6h': '6 Stunden',
        '12h': '12 Stunden',
        '24h': '24 Stunden',
        '7d': '7 Tage',
        '30d': '30 Tage',
      },
      errorText: 'Die Metriken konnten nicht geladen werden.',
      noReadings: 'Diese Maschine hat noch keine Messwerte gemeldet.',
      line: {
        used: 'belegt',
        received: 'empfangen',
        transmitted: 'gesendet',
        committed: 'zugeteilt',
        live: 'aktiv',
        daemon: 'Daemon',
        loaded: 'geladen',
      },
    },
    deploy: {
      action: 'Ausrollen…',
      toEnvironment: 'In Umgebung',
      title: '{service} nach {environment} ausrollen',
      intro: 'Das rollt Version {version} aus; die Umgebung läuft danach damit.',
      errorText: 'Die Umgebungen konnten nicht geladen werden.',
      emptyText: 'Es gibt keine Umgebung zum Ausrollen.',
      upToDate: 'aktuell',
      first: 'erster Rollout',
      deleting: 'wird gelöscht',
      serverType: 'Servertyp',
      serverTypesError: 'Die Servertypen konnten nicht geladen werden.',
      serverTypeHint:
        'Der Service lief hier noch nie, dieser Rollout bringt also seine Maschine mit.',
      chooseServerType: 'Servertyp wählen',
      submit: 'Version {version} ausrollen',
      submitting: 'Wird ausgerollt…',
      deployed: 'Version {version} ist auf dem Weg in die Umgebung {environment}.',
      failed: 'Der Rollout ist fehlgeschlagen.',
      allDeployments: 'Zu den Rollouts',
    },
    rotateSecrets: {
      action: 'Secrets rotieren…',
      /** Kopfzeile des Umgebungsmenüs: wo die Secrets liegen. */
      inEnvironment: 'In Umgebung',
      title: 'Secrets von {service} in {environment} rotieren',
      intro:
        'Das erzeugt eine neue Generation jedes Secrets, das der Service in dieser Umgebung hält, und eine Konfigurationsversion, die sie trägt.',
      warningOnDeploy:
        'Alles, was sich mit den aktuellen Zugangsdaten verbindet, funktioniert bis zum Deployment der neuen Version weiter und danach nicht mehr. Aktualisieren Sie Ihre Clients.',
      warningImmediate:
        'Der aktuelle Publish-Key funktioniert sofort nicht mehr. Aktualisieren Sie das Deployment-Ziel in Ihrer Site-Konfiguration, bevor Sie erneut veröffentlichen.',
      neverDeployed: 'hier nie deployt',
      notRunning: 'läuft nicht',
      errorText: 'Die Umgebungen konnten nicht gelesen werden.',
      emptyText: 'Es gibt keine Umgebungen, in denen Secrets rotiert werden können.',
      submit: 'Secrets rotieren',
      submitting: 'Rotiere…',
      rotated: 'Die Secrets von {environment} wurden rotiert. Version {version} trägt sie.',
      deployHint:
        'Was dort läuft, nutzt weiterhin die Secrets, mit denen es deployt wurde. Deployen Sie die neue Version, um die neuen zu aktivieren.',
      failed: 'Die Secrets konnten nicht rotiert werden.',
    },
    view: {
      errorText: 'Der Service konnte nicht geladen werden.',
      notFound: 'Service nicht gefunden.',
      edit: 'Bearbeiten',
      history: 'Ältere Version',
      actions: 'Service-Aktionen',
      tab: {
        configuration: 'Konfiguration',
        publish: 'Veröffentlichen',
        endpoints: 'Endpunkte',
        connect: 'Verbinden',
        logs: 'Logs',
        metrics: 'Metriken',
        backups: 'Backups',
        exports: 'Exporte',
        activityLog: 'Protokoll',
      },
      artifact: {
        sha256: 'SHA-256',
        errorText:
          'Die hochgeladenen Dateien konnten nicht gelesen werden, daher fehlen Datei und Prüfsumme.',
      },
      link: {
        unknownService: 'unbekannter Service',
        errorText:
          'Die verknüpften Services konnten nicht gelesen werden, daher fehlen ihre Namen und Variablen.',
      },
    },
  },
  dynamicForm: {
    addItem: '{title} hinzufügen',
    noEntries: 'Noch keine Einträge.',
    noCustomControl: 'Für "{type}" ist kein Bedienelement registriert.',
    noItems: 'Noch keine Elemente.',
    invalidItem: 'Unvollständig - entfernen oder erneut hinzufügen.',
    atMaxItems: 'Es können nicht mehr als {count} hinzugefügt werden.',
    belowMinItems: 'Mindestens {count} müssen in der Liste sein, damit gespeichert werden kann.',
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
    entityList: {
      noSource: "Für '{entity}' ist keine Datenquelle registriert.",
      loadFailed: '{label} konnten nicht geladen werden.',
    },
    environmentEntityList: {
      environment: 'Umgebung',
      pickEntity: 'Eintrag wählen…',
      pickEnvironment: 'Umgebung wählen…',
      loadFailed: 'Die Einträge konnten nicht geladen werden.',
    },
    serviceLink: {
      needsService: 'Verfügbar, sobald der Service angelegt ist.',
      empty: 'Noch keine Verknüpfungen.',
      add: 'Verknüpfung hinzufügen',
      remove: 'Verknüpfung entfernen',
      service: 'Service',
      pickService: 'Service wählen…',
      groups: 'Variablen',
      groupsHint: 'Wählen Sie die Variablengruppen, die die Anwendung erhält.',
      noGroups: 'Dieser Service bietet keine Variablen an.',
      loadFailed: 'Die Services konnten nicht geladen werden.',
      groupsFailed: 'Die Variablen dieses Services konnten nicht geladen werden.',
      secret: 'geheim',
      cancel: 'Abbrechen',
      confirm: 'Verknüpfen',
    },
  },
};
