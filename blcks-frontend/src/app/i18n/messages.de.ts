import { help } from './help-text';
import { plural } from './message-format';
import type { Messages } from './messages.en';

/**
 * The German catalog. The `: Messages` annotation makes a missing or misspelled key fail the build,
 * so keep it. Nouns are capitalized, and `Server` is invariant in the plural, so both forms are
 * spelled out rather than left to the `other` fallback.
 *
 * The reader is addressed formally (`Sie`, `Ihr`), never with `du`. Infrastructure terms stay
 * English - Service, Deployment, Environment, Domain, Page, Link, Secret, Backup, Request. The tenant's own
 * account is `Konto`. To deploy is `ausrollen`; a deployment stays `Deployment`.
 */
export const de: Messages = {
  common: {
    loading: 'Wird geladen...',
    cancel: 'Abbrechen',
    close: 'Schließen',
    yes: 'Ja',
    no: 'Nein',
    add: 'Hinzufügen',
    remove: 'Entfernen',
    save: 'Speichern',
    saving: 'Wird gespeichert...',
    creating: 'Wird erstellt...',
    select: 'Auswählen...',
    back: 'Zurück',
    continue: 'Weiter',
    refresh: 'Aktualisieren',
    checking: 'Wird geprüft...',
    deleteAction: 'Löschen...',
    delete: 'Löschen',
    deleting: 'Wird gelöscht...',
    removing: 'Wird entfernt...',
    list: {
      errorText: 'Die Daten konnten nicht geladen werden.',
      emptyText: 'Noch nichts vorhanden.',
    },
    column: {
      name: 'Name',
      status: 'Status',
      provisionerStatus: 'Provisioner-Status',
      health: 'Verfügbarkeit',
      type: 'Typ',
      serviceType: 'Service-Typ',
      value: 'Wert',
      created: 'Erstellt',
      updated: 'Aktualisiert',
      version: 'Version',
      environment: 'Environment',
      environments: 'Environments',
      service: 'Service',
      server: 'Server',
      serverType: 'Servertyp',
      time: 'Zeit',
      servedAt: 'Erreichbar unter',
    },
    tab: {
      configuration: 'Konfiguration',
      publish: 'Veröffentlichen',
      endpoints: 'Endpunkte',
      connect: 'Verbinden',
      logs: 'Logs',
      metrics: 'Metriken',
      backups: 'Backups',
      exports: 'Takeouts',
      activityLog: 'Protokoll',
    },
    endpoints: {
      errorText: 'Die Endpunkte konnten nicht geladen werden.',
    },
    deployedIn: 'Ausgerollt in',
    notDeployed: 'Noch nirgends ausgerollt.',
    notDeployedAnywhere:
      'Noch nirgends ausgerollt. Rollen Sie zuerst eine Version in ein Environment aus.',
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
      windowIncomplete: 'Gib eine Start- und eine Endzeit ein.',
      windowEmpty: 'Das Ende muss sich vom Start unterscheiden.',
      windowStep: 'Start und Ende müssen Vielfache von {step} Minuten sein.',
      windowTooShort: 'Das Fenster muss mindestens {min} lang sein.',
      windowTooLong: 'Das Fenster darf höchstens {max} lang sein.',
      weekdaysRequired: 'Wähle mindestens einen Tag.',
      monthDayRequired: 'Wähle die Woche und den Tag.',
    },
    timeWindow: {
      start: 'Start (UTC)',
      end: 'Ende (UTC)',
      summary: '{start} – {end} UTC · {duration}',
      nextDay: 'endet am nächsten Tag',
      local: 'In deiner Zeitzone: {start} – {end}',
      limits: 'Zwischen {min} und {max}, in Schritten von {step} Minuten.',
    },
    recurrence: {
      kind: {
        daily: 'Täglich',
        weekly: 'Wöchentlich',
        monthly: 'Monatlich',
      },
      days: 'Tage',
      week: 'Woche im Monat',
      day: 'Tag',
      weeks: {
        FIRST: 'Erste',
        SECOND: 'Zweite',
        THIRD: 'Dritte',
        FOURTH: 'Vierte',
        LAST: 'Letzte',
      },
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
      idle: 'idle',
      working: 'in Arbeit',
      pending: 'ausstehend',
      // Nur ein Deployment kennt `waiting`, und es wartet immer auf seinen Server.
      waiting: 'wartet auf Server',
      error: 'Fehler',
      unknown: 'unbekannt',
      missing: 'fehlt',
      mismatch: 'abweichend',
      // Takeout-Status
      created: 'eingereiht',
      running: 'läuft',
      finished: 'fertig',
      failed: 'fehlgeschlagen',
      expired: 'abgelaufen',
    },
    vcpus: plural({ one: '{count} vCPU', other: '{count} vCPUs' }),
    serviceTitle: '{type}-Service {name}',
    serviceListTitle: '{type}-Services',
    serviceType: {
      'java-spring': 'Java Spring',
      'postgresql-standalone': 'PostgreSQL',
      'php-fpm': 'PHP',
      'keycloak-standalone': 'Keycloak',
      pages: 'Pages',
    },
    providerType: {
      'hetzner-cloud': 'Hetzner Cloud',
      aws: 'AWS',
      libvirt: 'libvirt',
    },
    // Phrased as availability, to match the Verfügbarkeit column heading.
    healthValue: {
      healthy: 'verfügbar',
      not_checked: 'nicht geprüft',
      unhealthy: 'nicht verfügbar',
      unknown: 'unbekannt',
      OK: 'ok',
      MISSING: 'fehlt',
      MISMATCH: 'abweichend',
    },
    help: {
      title: 'Hilfe',
      open: 'Hilfe',
      openLabel: 'Hilfe öffnen',
      closeLabel: 'Hilfe schließen',
      tabHeading: 'Tab: {label}',
      terms: 'Begriffe',
      none: 'Für diese Seite gibt es noch keine Hilfe.',
      fieldOpenLabel: '{label} erklären',
      fieldCloseLabel: 'Erklärung zu {label} ausblenden',
      shortcut:
        'Drücken Sie ? auf einer beliebigen Seite, um die Hilfe zu öffnen oder zu schließen.',
    },
    glossary: {
      environment: {
        title: 'Environment',
        text: 'Eine Stufe, in der Ihre Services laufen. Jedes Environment hat eigene Server, Secrets, Backups und Logs.',
      },
      service: {
        title: 'Service',
        text: 'Eine Anwendung, eine statische Website, ein PostgreSQL-Service oder etwas anderes. Ein Service hat einen Typ und eine versionierte Konfiguration.',
      },
      serviceType: {
        title: 'Service-Typ',
        text: 'Die Art des Services: Pages für statische Websites, Java Spring für Spring-Boot-Anwendungen, PostgreSQL für Datenbank-Services. Der Typ bestimmt, welche Funktionen, wie z. B. Metriken und Logs, ein Service hat.',
      },
      link: {
        title: 'Link',
        text: 'Eine Verbindung von einem Service zu einem anderen Service Ihres Kontos. Der verlinkende Service erhält Umgebungsvariablen vom Ziel und kann diese direkt erreichen.',
      },
      deployment: {
        title: 'Deployment',
        text: 'Ein Rollout einer Version eines Services in ein Environment. Ein neueres Deployment ersetzt das ältere.',
      },
      activeDeployment: {
        title: 'Aktives Deployment',
        text: 'Das neueste Deployment eines Services.',
      },
      serviceEnvironment: {
        title: 'Service-Environment',
        text: 'Ein Service, wie er in einem Environment existiert. Es bewahrt, was über Deployments hinweg gleich bleibt: auf welchen Servern der Service läuft und seine Secrets dort.',
      },
      server: {
        title: 'Server',
        text: 'Ein virtueller oder physischer Server. Das erste Deployment eines Services in ein Environment erstellt seinen Server, und das Löschen des Deployments entfernt ihn wieder.',
      },
      serverType: {
        title: 'Servertyp',
        text: 'Die Größe eines Servers: CPUs, Arbeitsspeicher und Festplatte. Sie wählen sie aus, wenn ein Deployment einen neuen Server erstellt.',
      },
      domain: {
        title: 'Domain',
        text: 'Eine Ihrer eigenen Adressen. Eine Domain verweist auf einen Service in einem Environment.',
      },
      sbom: {
        title: 'SBOM',
        text: 'Die Liste der Software, die ein Server installiert hat. Der Server scannt sich selbst.',
      },
      provisionerStatus: {
        title: 'Provisioner-Status',
        text: 'Was Solidblocks gerade tut: idle, wenn nichts zu tun ist, pending oder working, während es etwas ändert, error, wenn eine Änderung fehlgeschlagen ist.',
      },
      health: {
        title: 'Verfügbarkeit',
        text: 'Ob ein Server, ein Deployment oder etwas anderes antwortet.',
      },
    },
  },
  sideBar: {
    section: 'Verwalten',
    home: 'Start',
    services: 'Services',
    domains: 'Domains',
    deployments: 'Deployments',
    servers: 'Server',
    environments: 'Environments',
    activityLog: 'Protokoll',
    cli: 'CLI',
    tutorial: 'Tutorial',
    logout: 'Abmelden',
    openLabel: 'Navigation öffnen',
    closeLabel: 'Navigation schließen',
  },
  landing: {
    register: 'Registrieren',
    registerTitle: 'Konto erstellen',
    registerText:
      'Managed Services ohne das ganze Drumherum - mit einem Menschen, wenn Sie einen brauchen. Veröffentlichen Sie statische Websites mit einem einzigen hugo deploy, starten Sie verwaltete PostgreSQL-Datenbanken oder bringen Sie eigene Services mit - auf Ihren eigenen Domains mit automatischem HTTPS. Backups, Monitoring und Updates sind immer inklusive, und Ihre Daten gehören Ihnen: Nehmen Sie jederzeit alles mit und gehen Sie, wann immer Sie wollen. Erstellen Sie ein kostenloses Konto und bringen Sie Ihren ersten Service in wenigen Minuten online.',
    login: 'Anmelden',
    loginTitle: 'Willkommen zurück',
    loginText: 'Mit einem bestehenden Konto anmelden.',
    brand: 'Solidblocks',
    imprint: 'Impressum',
  },
  home: {
    title: 'Konto',
    tenantTitle: 'Konto {name}',
    subtitle:
      'Beginnen Sie mit einem Service, den Sie betreiben wollen. Erstellen Sie ein Environment, in dem er läuft. Ein Deployment bringt dann eine Version dieses Services in das Environment und hält sie in Betrieb.',
  },
  register: {
    title: 'Registrieren',
    success:
      '{name} ({email}) wurde registriert. Folgen Sie dem Link in der E-Mail, um Ihr Passwort zu setzen.',
    mailPending:
      '{name} ({email}) wurde registriert, aber die E-Mail mit dem Link zum Abschließen der Registrierung konnte nicht gesendet werden. Fordern Sie die E-Mail unten erneut an.',
    noMail: 'Keine E-Mail bekommen? Fordern Sie sie erneut an:',
    resend: 'E-Mail erneut senden',
    resending: 'Wird gesendet...',
    resent: 'Die E-Mail zum Abschließen der Registrierung ist unterwegs.',
    resendFailed: 'Die E-Mail konnte nicht angefordert werden.',
    name: 'Name',
    nameHint:
      'Der Name bestimmt die Adresse aller Services, die keine Ihrer eigenen Domains verwenden:',
    email: 'E-Mail',
    submit: 'Registrieren',
    submitting: 'Wird registriert...',
    back: 'Zur Startseite',
    failed: 'Die Registrierung ist fehlgeschlagen.',
  },
  activityLog: {
    list: {
      title: 'Protokoll',
      subtitle: 'Alles, was in diesem Konto passiert ist.',
      errorText: 'Das Protokoll konnte nicht geladen werden.',
      emptyText: 'Noch keine Aktivitäten.',
      column: {
        severity: 'Level',
        scope: 'Bereich',
        message: 'Nachricht',
      },
    },
    severity: {
      info: 'Info',
      warning: 'Warnung',
      error: 'Fehler',
    },
    service: {
      subtitle: 'Was sich an diesem Service und an jedem seiner Deployments geändert hat.',
      allEnvironments: 'alle',
    },
    deployment: {
      subtitle: 'Was sich an diesem Deployment geändert hat.',
    },
    server: {
      subtitle: 'Was sich an diesem Server geändert hat.',
    },
  },
  welcome: {
    dialog: {
      title: 'Willkommen bei Solidblocks',
      doNotShowAgain: 'Nicht mehr anzeigen',
    },
  },
  notFound: {
    title: 'Seite nicht gefunden',
    text: 'Unter dieser Adresse gibt es keine Seite.',
    home: 'Zur Startseite',
  },
  tutorial: {
    title: 'Tutorial',
    errorText: 'Das Tutorial konnte nicht geladen werden.',
  },
  imprint: {
    title: 'Impressum',
    errorText: 'Das Impressum konnte nicht geladen werden.',
    back: 'Zur Startseite',
  },
  cli: {
    title: 'CLI',
    subtitle: 'Das Kommandozeilenwerkzeug für Solidblocks',
    intro:
      'Mit blcks-cli arbeiten Sie auf der Kommandozeile mit Solidblocks. Laden Sie die Version für Ihr Betriebssystem herunter, und melden Sie sich damit an.',
    archLabel: 'Architektur',
    platformLabel: 'Betriebssystem',
    downloadHint: 'Laden Sie die Datei für Ihr Betriebssystem herunter:',
    downloadLabel: '{file} herunterladen',
    installHint: 'Installieren Sie sie dann:',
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
      subtitle: 'die Orte, in die Ihre Services ausgerollt werden',
      count: plural({ one: '{count} Environment', other: '{count} Environments' }),
    },
    list: {
      title: 'Environments',
      subtitle:
        'In einem Environment laufen Ihre Services. Jedes Environment hat seine eigenen Server, Backups, Secrets und Logs.',
      action: 'Environment erstellen',
      errorText: 'Die Environments konnten nicht geladen werden.',
      emptyText: 'Noch keine Environments.',
      column: {
        resourceId: 'Resource ID',
      },
    },
    add: {
      title: 'Environment erstellen',
      label: 'Name des Environments',
      description:
        'Kleinbuchstaben, Ziffern und Bindestriche, beginnend mit einem Buchstaben. Der Name kann später nicht geändert werden.',
      submit: 'Environment erstellen',
      submitting: 'Wird erstellt...',
      invalidFormat:
        'Muss mit einem Buchstaben beginnen und darf nur Kleinbuchstaben, Ziffern und Bindestriche enthalten.',
      failed: 'Das Environment konnte nicht erstellt werden.',
      help: help({
        summary:
          'Der Name kennzeichnet das Environment in der Console, in blcks-cli und in den Namen seiner Server.',
        body: [
          'Verwenden Sie ein kurzes Wort, das sagt, wofür das Environment da ist, etwa staging oder production.',
        ],
        terms: ['environment'],
      }),
    },
    view: {
      title: 'Environment {name}',
      subtitle:
        'Ein Environment mit eigenen Servern, Backups, Secrets und Logs. Unten sehen Sie, was darin ausgerollt ist und auf welchen Servern es läuft.',
      errorText: 'Das Environment konnte nicht geladen werden.',
      help: help({
        summary:
          'Ein Environment ist ein Ort, an dem Ihre Services laufen, mit eigenen Servern, Secrets, Backups und Logs.',
        body: [
          'Ihr Konto beginnt mit einem Standard-Environment. Erstellen Sie weitere, zum Beispiel ein Staging- und ein Produktions-Environment.',
          'Ein Service gelangt über ein Deployment in ein Environment. Das erste Deployment eines Services in ein Environment erstellt einen Server, und das Löschen des Deployments entfernt ihn wieder.',
        ],
        terms: ['environment', 'deployment', 'server'],
      }),
      tab: {
        activeDeployments: 'Aktive Deployments',
        maintenanceWindow: 'Wartungsfenster',
      },
      tabHelp: {
        activeDeployments: help({
          summary:
            'Die Server dieses Environments und die Services, die auf jedem von ihnen laufen.',
          body: [
            'Ein Server ohne Service bleibt in der Liste, weil er weiterhin zum Environment gehört. Ein Service ohne eigenen Server, etwa eine statische Website, steht unter den Servern.',
          ],
          terms: ['activeDeployment', 'server'],
        }),
        maintenanceWindow: help({
          summary:
            'Wann Solidblocks die Server dieses Environments stören darf, zum Beispiel für einen Neustart mit einem neuen Kernel.',
          body: [
            'Ein Environment hat ein Wartungsfenster oder keines. Es wiederholt sich täglich, an bestimmten Wochentagen oder an einem Tag im Monat, und seine Zeiten sind UTC. Ein Fenster, dessen Ende vor dem Start liegt, endet am nächsten Tag.',
            'Ohne Fenster startet Solidblocks die Server des Environments nicht von sich aus neu.',
          ],
          terms: ['environment', 'server'],
        }),
      },
      activeDeployments: {
        description:
          'Die Server dieses Environments und die Services, die auf jedem von ihnen laufen. Ein ' +
          'Server ohne Service bleibt in der Liste, weil er weiterhin zum Environment gehört.',
        errorText: 'Was im Environment läuft, konnte nicht geladen werden.',
        emptyText:
          'In diesem Environment läuft noch nichts. Das erste Deployment eines Services hierher erstellt einen Server.',
        noDeployments: 'Nichts ausgerollt',
        withoutServer: 'Ohne Server',
        withoutServerHint:
          'Diese Services werden über Solidblocks betrieben und laufen auf keinem eigenen Server.',
      },
      maintenanceWindow: {
        description:
          'Wann ausstehende Wartungsaktionen ausgeführt werden, zum Beispiel ein Neustart mit einem neuen Kernel. Alle Zeiten sind UTC.',
        errorText: 'Das Wartungsfenster konnte nicht geladen werden.',
        none: 'Dieses Environment hat kein Wartungsfenster. Solidblocks startet seine Server nicht von sich aus neu.',
        set: 'Fenster festlegen',
        edit: 'Bearbeiten',
        failed: 'Das Wartungsfenster konnte nicht gespeichert werden.',
        removeFailed: 'Das Wartungsfenster konnte nicht entfernt werden.',
        recurrenceLabel: 'Wiederholung',
        timeLabel: 'Zeit',
        endsNextDay: 'Das Fenster endet am Tag nach seinem Start.',
        next: 'Nächstes Fenster',
        yourTime: 'deine Zeit',
        schedule: {
          time: '{start} – {end} UTC',
          daily: 'Jeden Tag, {time}',
          weekly: 'Jeden {days}, {time}',
          monthly: 'Am {week} {day} jedes Monats, {time}',
          weeks: {
            FIRST: 'ersten',
            SECOND: 'zweiten',
            THIRD: 'dritten',
            FOURTH: 'vierten',
            LAST: 'letzten',
          },
        },
      },
    },
  },
  deployments: {
    delete: {
      title: '{service} aus {environment} löschen',
      intro:
        'Das entfernt den Service aus dem Environment und entfernt den Server, auf dem er läuft. Das Entfernen läuft im Hintergrund und wird bis zum Ende als „wird gelöscht“ angezeigt.',
      failed: 'Das Deployment konnte nicht gelöscht werden.',
      deleting: 'wird gelöscht',
      deleted: 'gelöscht',
    },
    view: {
      title: 'Deployment von {service} in {environment}',
      subtitle: 'Eine Version eines Services, die in einem Environment läuft.',
      actions: 'Deployment-Aktionen',
      errorText: 'Das Deployment konnte nicht geladen werden.',
      help: help({
        summary: 'Ein Deployment ist eine Version eines Services, ausgerollt in ein Environment.',
        body: [
          'Die Übersicht zeigt, welche Version läuft, was Solidblocks gerade mit ihr tut und ob sie antwortet. Ein neueres Deployment desselben Services in dasselbe Environment ersetzt dieses.',
          'Löschen entfernt den Service aus dem Environment: Das Deployment wird von seinem Server genommen, und der Server wird entfernt. Der Service selbst und seine Konfiguration bleiben, und Sie können ihn erneut ausrollen.',
        ],
        terms: [
          'deployment',
          'activeDeployment',
          'serviceEnvironment',
          'provisionerStatus',
          'health',
        ],
      }),
      tabHelp: {
        publish: help({
          summary: 'Wie Sie Inhalte in diesem Environment veröffentlichen.',
          body: [
            'Tragen Sie das hier gezeigte Deployment-Ziel in Ihre Hugo-Site-Konfiguration ein und veröffentlichen Sie mit `hugo deploy`, mit den Anmeldedaten dieses Environments. Jeder S3-Client funktioniert auf dieselbe Weise.',
          ],
          terms: ['deployment', 'domain'],
        }),
        logs: help({
          summary:
            'Die Logzeilen, die der Server dieses Deployments geschrieben hat, neueste zuletzt.',
          body: ['Die letzten sieben Tage des Logs, neue Einträge werden automatisch geladen.'],
          terms: ['deployment', 'server'],
        }),
        metrics: help({
          summary: 'Metriken dieses Deployments.',
          body: [
            'Ein Service auf eigenem Server zeigt die Metriken dieses Servers: CPU, Arbeitsspeicher, Festplatte und bei einem Java-Service die JVM. Eine Website zeigt stattdessen die Zugriffe des Environments. Wählen Sie das Zeitfenster oben aus.',
            'Eine gestrichelte Linie über die Diagramme markiert ein Deployment im Zeitfenster.',
          ],
          terms: ['deployment', 'server'],
        }),
        endpoints: help({
          summary: 'Wie dieses Deployment erreichbar ist.',
          body: [
            'Eine PostgreSQL-Instanz antwortet mit Host, Port und Anmeldedaten. Eine Anwendung und eine Website antworten mit den Adressen, unter denen sie erreicht werden können.',
          ],
          terms: ['deployment', 'domain'],
        }),
        connect: help({
          summary:
            'Verbinden Sie sich von Ihrem lokalen Rechner aus mit dem Server dieses Deployments, mit blcks-cli.',
          body: ['Der Befehl öffnet einen Tunnel zu einem Port, den der Service exportiert.'],
          terms: ['deployment', 'server'],
        }),
        backups: help({
          summary: 'Die Backups der PostgreSQL-Instanz dieses Deployments.',
          body: ['Das erste Backup entsteht am Ende des Deployments, spätere nach Zeitplan.'],
          terms: ['deployment', 'environment'],
        }),
        exports: help({
          summary: 'Nehmen Sie die Daten dieses Deployments als ZIP-Archiv mit.',
          body: [
            'Ein Takeout wird im Hintergrund vorbereitet und kann eine Weile dauern. Das Archiv wird einige Tage aufbewahrt und dann gelöscht, laden Sie es also bald nach der Fertigstellung herunter.',
          ],
          terms: ['deployment'],
        }),
        activityLog: help({
          summary: 'Was Solidblocks mit diesem Deployment getan hat.',
          body: [
            'Jedes Deployment schreibt hierher: was geändert wurde, was nicht geändert werden konnte und warum.',
          ],
          terms: ['deployment', 'provisionerStatus'],
        }),
      },
      logs: {
        errorText: 'Die Logs konnten nicht geladen werden.',
        emptyText: 'Keine Logzeilen in den letzten sieben Tagen.',
        searchPlaceholder: 'Logs durchsuchen',
        live: 'Live',
        deploymentOnly: 'Nur dieses Deployment',
        column: {
          level: 'Level',
          message: 'Nachricht',
        },
      },
    },
    listOverview: {
      subtitle: 'Ihre Services, wie sie gerade laufen, eine Version pro Environment',
      count: plural({ one: '{count} Deployment', other: '{count} Deployments' }),
    },
    list: {
      title: 'Deployments',
      subtitle:
        'Ein Deployment ist ein Rollout eines Services in ein Environment. Es erstellt den Server, auf dem es läuft. Rollen Sie eine neuere Version desselben Services aus, um es zu ersetzen.',
      errorText: 'Die Deployments konnten nicht geladen werden.',
      emptyText: 'Noch keine Deployments. Erstellen Sie Ihr erstes.',
      action: 'Deployment erstellen',
    },
    wizard: {
      title: 'Deployment erstellen',
      subtitle:
        'Wählen Sie einen Service und ein Environment aus, und Solidblocks rollt ihn für Sie aus.',
      errorText: 'Die Deployment-Optionen konnten nicht geladen werden.',
      selectService: 'Service auswählen',
      noServices: 'Keine Services vorhanden. Erstellen Sie zuerst einen Service.',
      selectVersion: 'Version auswählen',
      loadingVersions: 'Versionen werden geladen...',
      versionsErrorText: 'Die Versionen dieses Services konnten nicht geladen werden.',
      noVersions:
        'Für diesen Service sind keine Versionen gespeichert - die aktuelle Konfiguration wird ausgerollt.',
      selectEnvironment: 'Environment auswählen',
      noEnvironments: 'Keine Environments vorhanden.',
      defaultEnvironment: 'Standard',
      selectServerType: 'Servertyp für den neuen Server auswählen',
      chooseServerType: 'Servertyp auswählen',
      noServerTypes: 'Keine Servertypen vorhanden.',
      currentServer:
        'Dieser Service ist in diesem Environment bereits ausgerollt und bleibt auf seinem Server:',
      noServerAssigned: 'Dieses Deployment läuft ohne Server.',
      submit: 'Deployment erstellen',
      failed: 'Das Deployment konnte nicht erstellt werden.',
      required: {
        service: 'Wählen Sie einen Service aus, um fortzufahren.',
        version: 'Wählen Sie eine Version aus, um fortzufahren.',
        environment: 'Wählen Sie ein Environment aus, um fortzufahren.',
        serverType: 'Wählen Sie einen Servertyp aus, um fortzufahren.',
      },
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle:
        'Hier verbinden Sie Ihre eigenen Domains. Erstellen Sie eine Domain und verbinden Sie sie mit einem Service in einem Environment.',
      errorText: 'Die Domains konnten nicht geladen werden.',
      emptyText: 'Noch keine Domains. Erstellen Sie Ihre erste.',
      action: 'Domain erstellen',
    },
    listOverview: {
      subtitle: 'Ihre eigenen Adressen für Ihre Services',
      count: plural({ one: '{count} Domain', other: '{count} Domains' }),
    },
    view: {
      title: 'Domain {name}',
      actions: 'Domain-Aktionen',
      subtitle:
        'Diese Domain verweist auf einen Service in einem Environment. Hier sehen Sie, ob die Adresse richtig eingerichtet ist.',
      errorText: 'Die Domain konnte nicht geladen werden.',
      help: help({
        summary:
          'Eine Domain ist eine Ihrer eigenen Adressen, verbunden mit einem Service in einem Environment.',
        body: [
          'Erstellen Sie die Domain hier und legen Sie dann bei Ihrem DNS-Anbieter die entsprechenden Einträge an. Solidblocks prüft die Einträge regelmäßig, und die Verfügbarkeit der Domain zeigt, ob sie korrekt sind.',
        ],
        terms: ['domain', 'service', 'environment', 'health'],
      }),
      tab: {
        verify: 'Verifizierung',
      },
      tabHelp: {
        configuration: help({
          summary: 'Die Einstellungen der Domain.',
          body: [
            'Der Name kann nicht geändert werden. Weitere Einstellungen hat eine Domain noch nicht.',
          ],
          terms: ['domain'],
        }),
        verify: help({
          summary: 'Die DNS-Einträge, die die Domain braucht, und ob Ihr DNS-Anbieter sie hat.',
          body: [
            'Legen Sie jeden Eintrag genau wie gezeigt an. Ein Eintrag ist `OK`, wenn er übereinstimmt, `fehlt`, wenn es keinen gibt, und `abweichend`, wenn er woandershin zeigt.',
            'Der TXT-Eintrag beweist, dass die Domain Ihnen gehört. Legen Sie ihn an und verifizieren Sie dann die Domain. Bis dahin ist die Domain ausstehend und kann nicht mit einer Page verbunden werden.',
          ],
          terms: ['domain', 'health'],
        }),
      },
    },
    add: {
      title: 'Domain erstellen',
      label: 'Domainname',
      description:
        'Ein vollständig qualifizierter Domainname, z. B. example.com. Er kann später nicht geändert werden.',
      submit: 'Domain erstellen',
      submitting: 'Wird erstellt...',
      invalidFormat: 'Muss ein Domainname wie „example.com“ sein.',
      failed: 'Die Domain konnte nicht erstellt werden.',
      help: help({
        summary:
          'Der vollständige Name der Domain, die Ihnen gehört, so wie Sie ihn in einen Browser eingeben würden.',
        body: [
          'Schreiben Sie den Namen ohne Protokoll und ohne Pfad: example.com oder www.example.com. Eine Subdomain ist hier eine eigene Domain.',
          'Solidblocks registriert keine Domains. Die Domain muss bei Ihrem DNS-Anbieter existieren, bevor ihre Einträge verifiziert werden können.',
        ],
        terms: ['domain'],
      }),
    },
    delete: {
      title: '{domain} löschen',
      intro:
        'Entfernt die Domain aus Ihrem Konto. Services bleiben unverändert, aber unter dieser Adresse wird nichts mehr bereitgestellt.',
      failed: 'Die Domain konnte nicht gelöscht werden.',
    },
    configuration: {
      immutable: 'Der Domainname kann später nicht geändert werden.',
    },
    verification: {
      column: 'Verifiziert',
      verified: 'Verifiziert',
      pending: 'Ausstehend',
    },
    verify: {
      errorText: 'Der Status konnte nicht geladen werden.',
      title: 'Status',
      hint: 'Legen Sie diese DNS-Einträge für die Domain an. Der TXT-Eintrag beweist, dass die Domain Ihnen gehört. Die Adresseinträge prüft Solidblocks regelmäßig erneut.',
      record: 'Eintrag',
      found: 'Gefunden',
      copyLabel: 'den Wert des {type}-Eintrags',
      action: 'Jetzt verifizieren',
      verifying: 'Wird verifiziert...',
      verifiedAt: 'Verifiziert am',
      pendingHint: 'Legen Sie den TXT-Eintrag an und verifizieren Sie dann die Domain.',
      failed: 'Die Domain konnte nicht verifiziert werden.',
    },
  },
  javaSpring: {
    list: {
      subtitle:
        'Erstellen Sie Java-Spring-Services und rollen Sie sie in ein Environment aus. Solidblocks erstellt den Server und hält die Anwendung am Laufen.',
      errorText: 'Die Java-Spring-Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Java-Spring-Services. Erstellen Sie Ihren ersten.',
      action: 'Service erstellen',
    },
    view: {
      errorText: 'Der Java-Spring-Service konnte nicht geladen werden.',
    },
    endpoints: {
      noAddressText:
        'Noch keine Adresse. Machen Sie auf dem Tab Konfiguration einen Port öffentlich.',
    },
    version: {
      pageTitle: '{title}, Version {version}',
      subtitle:
        'Eine ältere Version des Services, mit ihrer Konfiguration, wie sie gespeichert wurde.',
      actions: 'Versionen',
      older: 'Ältere Version',
      newer: 'Neuere Version',
      current: 'Aktuelle Version',
      notFound: 'Diese Version gibt es nicht.',
      errorText: 'Die Versionen konnten nicht geladen werden.',
    },
  },
  postgresql: {
    list: {
      subtitle:
        'Ihre PostgreSQL-Services. Erstellen Sie einen und rollen Sie ihn dann in ein Environment aus. Solidblocks kümmert sich um den Server, die Backups und die Updates.',
      errorText: 'Die PostgreSQL-Services konnten nicht geladen werden.',
      emptyText: 'Noch keine PostgreSQL-Services. Erstellen Sie Ihren ersten.',
      action: 'Service erstellen',
    },
    view: {
      errorText: 'Der PostgreSQL-Service konnte nicht geladen werden.',
    },
    backups: {
      errorText: 'Die Backups konnten nicht geladen werden.',
      notDeployed: 'Dieser Service ist hier nicht ausgerollt, es gibt also noch keine Backups.',
      emptyText: 'Noch kein Backup. Das erste wird kurz nach dem Ausrollen der Instanz erstellt.',
      deploying:
        'Diese Instanz wird noch erstellt. Ihr erstes Backup wird am Ende des Rollouts erstellt.',
      repositoryProblem:
        'Das Backup-Repository dieser Instanz kann nicht gelesen werden. Wenden Sie sich an den Support.',
      running: 'ein Backup läuft',
      failed: 'fehlgeschlagen',
      recoveryWindow: plural({
        one: 'Backups werden {count} Tag lang aufbewahrt.',
        other: 'Backups werden {count} Tage lang aufbewahrt.',
      }),
      type: { full: 'vollständig', diff: 'differenziell', incr: 'inkrementell' },
      column: {
        label: 'Backup',
        started: 'Gestartet',
        finished: 'Beendet',
        size: 'Datenbankgröße',
        repository: 'Gespeicherte Größe',
      },
    },
    endpoints: {
      host: 'Host',
      port: 'Port',
      database: 'Datenbank',
      user: 'Datenbankbenutzer',
      password: 'Passwort',
      jdbc: 'JDBC-URL',
      copyPassword: 'das Passwort',
      copyJdbc: 'die JDBC-URL',
      way: { general: 'Allgemein' },
      describeGeneral: 'Verbinden Sie sich als Superuser mit der Datenbank „{database}“.',
      describeDatabase: 'Verbinden Sie sich als Admin-Benutzer mit der Datenbank „{database}“.',
      noHost: 'Der Server in diesem Environment hat noch keine Adresse gemeldet.',
    },
  },
  pages: {
    list: {
      subtitle:
        'Erstellen Sie eine Page, um eine statische Website zu veröffentlichen, und Solidblocks liefert sie mit HTTPS aus. Verbinden Sie eine Ihrer Domains, um sie unter Ihrer eigenen Adresse auszuliefern.',
      errorText: 'Die Pages konnten nicht geladen werden.',
      emptyText: 'Noch keine Pages. Erstellen Sie Ihre erste.',
      action: 'Page erstellen',
    },
    view: {
      errorText: 'Die Page konnte nicht geladen werden.',
    },
    endpoints: {
      notDeployedText:
        'Hier ist noch nichts ausgerollt, die Adresse antwortet also mit einer Wartungsseite.',
      noAddressText:
        'Noch keine Adresse. Verbinden Sie auf dem Tab Konfiguration eine Domain mit diesem Environment.',
      emptyText: 'Dieser Pages-Service hat keine Environments.',
    },
    metrics: {
      errorText: 'Die Metriken konnten nicht geladen werden.',
      emptyText: 'Keine Requests im gewählten Zeitfenster.',
      chartLabel: 'Requests nach HTTP-Statusklasse',
      kpi: {
        totalRequests: 'Requests gesamt',
        errorRate: 'Fehlerquote',
        errorHint: '4xx + 5xx',
        totalBytes: 'Ausgelieferte Bytes',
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
        label: 'Ausgelieferte Bytes',
        chartLabel: 'Ausgelieferte Bytes je Zeitfenster',
      },
      agents: {
        title: 'Clients',
        chartLabel: 'Requests nach Client im gewählten Zeitfenster',
        emptyText: 'Keine Client-Informationen für das gewählte Zeitfenster.',
        historyTitle: 'Clients im Zeitverlauf',
        historyChartLabel: 'Requests je Client-Typ und Zeitfenster',
        family: {
          browser: 'Browser',
          ai: 'KI-Crawler',
          search: 'Suchmaschinen',
          seo: 'SEO-Crawler',
          feed: 'Feed-Reader',
          script: 'Skripte und SDKs',
          scanner: 'Scanner und Probes',
          other: 'Nicht erkannt',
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
          other: 'Nicht erkannt',
        },
      },
    },
    publish: {
      targetHint:
        'Tragen Sie dieses Deployment-Ziel in Ihre Site-Konfiguration ein, um die Page mit hugo deploy zu deployen:',
      commandHint: 'und deployen Sie dann mit den Deployment-Anmeldedaten der Page:',
      copyTarget: 'das Deployment-Ziel',
      copyCommand: 'den Deploy-Befehl',
      secretKey: 'den Secret Key',
      credentialsErrorText: 'Die Deployment-Anmeldedaten konnten nicht geladen werden.',
      notDeployed:
        'Rollen Sie die Page zuerst in dieses Environment aus. Die Deployment-Anmeldedaten werden beim ersten Ausrollen erstellt.',
    },
  },
  servers: {
    listOverview: {
      subtitle: 'die Server, die für Ihre Deployments erstellt wurden',
      count: plural({ one: '{count} Server', other: '{count} Server' }),
    },
    list: {
      title: 'Server',
      subtitle:
        'Das sind die Server, auf denen Ihre Deployments laufen. Das erste Deployment in ein Environment erstellt seinen Server. Öffnen Sie einen Server, um zu sehen, was darauf läuft und wie es ihm geht.',
      errorText: 'Die Server konnten nicht geladen werden.',
      emptyText: 'Noch keine Server. Das erste Deployment eines Services erstellt einen.',
      column: {
        providerType: 'Anbietertyp',
        vcpus: 'vCPUs',
        memory: 'Arbeitsspeicher',
        disk: 'Festplatte',
        deployment: 'Deployment',
      },
    },
    view: {
      title: 'Server {name}',
      subtitle: 'Der Server, auf dem ein Deployment läuft.',
      errorText: 'Der Server konnte nicht geladen werden.',
      help: help({
        summary: 'Ein virtueller Server, erstellt für ein Deployment.',
        body: [
          'Die Übersicht nennt den Anbieter, den Servertyp und die Größe des Servers. Solidblocks erstellt einen Server mit dem ersten Deployment eines Services in ein Environment und entfernt ihn, wenn dieses Deployment gelöscht wird.',
          'Ein erneutes Deployment landet auf dem Server, den der Service in diesem Environment schon hat.',
        ],
        terms: ['server', 'serverType', 'deployment', 'provisionerStatus', 'health'],
      }),
      tab: {
        sbom: 'SBOM',
        maintenance: 'Wartung',
      },
      tabHelp: {
        maintenance: help({
          summary: 'Ob dieser Server den Kernel ausführt, den er installiert hat.',
          body: [
            'Solidblocks fragt den Server alle 12 Stunden und nach jedem Update, welchen Kernel er ausführt und welchen Kernel er installiert hat. Ein Update, das einen neuen Kernel installiert, wirkt erst nach einem Neustart. Der Server startet nie von selbst neu.',
          ],
          terms: ['server'],
        }),
        sbom: help({
          summary: 'Die Software, die dieser Server installiert hat.',
          body: [
            'Der Server wird regelmäßig gescannt und sendet die Liste an Solidblocks. Suchen Sie nach Paketname, Version oder Paket-URL, um zu erfahren, ob ein Server ein bestimmtes Paket hat.',
          ],
          terms: ['sbom', 'server'],
        }),
        activityLog: help({
          summary: 'Was Solidblocks mit diesem Server getan hat.',
          body: [
            'Alle Aktionen, die für einen Server ausgelöst werden, erstellen hier einen Eintrag.',
          ],
          terms: ['server', 'provisionerStatus'],
        }),
      },
      sbom: {
        description:
          'Die Software, die auf diesem Server installiert ist. ' +
          'Suchen Sie nach Paketname, Version oder Paket-URL.',
        searchPlaceholder: 'Pakete durchsuchen',
        errorText: 'Die Pakete konnten nicht geladen werden.',
        emptyText: 'Noch keine Pakete. Der Server hat bisher keine Pakete gemeldet.',
        emptySearchText: 'Kein Paket passt zu Ihrer Suche.',
        scanned: 'Gescannt',
        column: {
          name: 'Paket',
        },
      },
      maintenance: {
        description: 'Aussgtehende Wartungsaufgaben für diesen Server.',
        errorText: 'Der Wartungszustand konnte nicht geladen werden.',
        notChecked:
          'Der Server wurde noch nicht geprüft. Solidblocks prüft ihn nach dem Start und alle 12 Stunden.',
        notInstalled:
          'Der Server kann nicht geprüft werden, weil needrestart nicht installiert ist. Solidblocks installiert es, wenn es den Server das nächste Mal aktualisiert.',
        failed:
          'Die letzte Prüfung des Servers ist fehlgeschlagen. Solidblocks versucht es bei der nächsten Prüfung erneut.',
        rebootRequired: 'Auf dem Server stehen Updates aus, die einen Neustart erfordern.',
        currentKernel: 'Aktueller Kernel',
        expectedKernel: 'Erwarteter Kernel',
        trigger: 'Wartung auslösen',
        triggering: 'Wird angefordert...',
        triggered:
          'Neustart angefordert. Solidblocks prüft den Server erneut und startet ihn dann neu.',
        triggerFailed: 'Der Neustart konnte nicht angefordert werden.',
        restarting: 'Der Server wird neu gestartet.',
        rebootInWindow: 'Er wird im nächsten Wartungsfenster neu gestartet:',
        noWindowBefore: 'Es ist kein Wartungsfenster festgelegt. Lege eines im',
        noWindowLink: 'Wartungsfenster des Environments',
        noWindowAfter: 'fest oder löse den Neustart manuell aus.',
        yourTime: 'deine Zeit',
      },
    },
  },
  services: {
    connect: {
      description:
        'Verbinden Sie sich von Ihrem lokalen Rechner aus mit diesem Service, mit blcks-cli.',
      errorText: 'Die Verbindungsdaten konnten nicht geladen werden.',
      command: 'Führen Sie diesen Befehl aus',
      copyCommand: 'den Connect-Befehl',
      notConnectable:
        'Dieser Service-Typ wird über Solidblocks bereitgestellt und läuft auf keinem eigenen ' +
        'Server, es gibt also nichts, wohin ein Tunnel führen könnte.',
      ports: {
        title: 'Ports',
        one: 'Dieser Service exportiert genau einen Port für blcks-cli.',
        several:
          'Dieser Service exportiert mehr als einen Port. Geben Sie mit --port an, mit welchem Sie sich verbinden wollen.',
        column: {
          port: 'Port',
          description: 'Beschreibung',
        },
      },
      devices: {
        title: 'Geräte',
        description: 'Die Geräte, die Ihre Services erreichen können.',
        errorText: 'Die Geräte konnten nicht geladen werden.',
        emptyText:
          'Noch keine Geräte. Das erste „blcks-cli connect“ registriert den lokalen Rechner, auf dem es läuft, als Gerät.',
        remove: 'Entfernen...',
        removeTitle: '{device} entfernen',
        removeIntro:
          'Das entfernt das Gerät aus Ihrem Konto. Es kann sich nicht mehr mit Ihren Services verbinden, sobald jeder Server aktualisiert wurde.',
        removeFailed: 'Das Gerät konnte nicht entfernt werden.',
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
        'Ein Service beschreibt, was Sie betreiben wollen: eine Anwendung, eine statische Website oder ein PostgreSQL-Service. Erstellen Sie hier einen Service und rollen Sie ihn dann in ein Environment aus, um ihn online zu bringen.',
      errorText: 'Die Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstellen Sie Ihren ersten.',
      action: 'Service erstellen',
    },
    listOverview: {
      subtitle: 'was Sie betreiben: Anwendungen, statische Websites und PostgreSQL-Services',
      count: plural({ one: '{count} verwalteter Service', other: '{count} verwaltete Services' }),
    },
    wizard: {
      title: 'Service erstellen',
      subtitle:
        'Wählen Sie den Service-Typ aus, den Sie erstellen wollen. Die Details ergänzen Sie im nächsten Schritt.',
      errorText: 'Die Service-Konfiguration konnte nicht geladen werden.',
      submit: 'Service erstellen',
      validateFailed: 'Der Schritt konnte nicht geprüft werden.',
      failed: 'Der Service konnte nicht erstellt werden.',
    },
    configuration: {
      pages: {
        create: { description: 'Statische Websites, bereitgestellt auf Ihren eigenen Domains' },
        steps: { general: { title: 'Allgemein' } },
        containers: { general: { title: 'Allgemein' } },
        options: {
          domains: {
            title: 'Domains',
            description:
              'Eigene Domains, die diese Page bereitstellen, und das Environment, in dem jede bereitgestellt wird.',
          },
        },
      },
      'java-spring': {
        create: { description: 'Ihre JVM-Services, zugeschnitten auf Spring-Boot-Anwendungen.' },
        steps: { general: { title: 'Allgemein' } },
        containers: {
          general: { title: 'Allgemein' },
          network: { title: 'Ports' },
          observability: { title: 'Monitoring' },
          environment: { title: 'Umgebungsvariablen' },
          links: { title: 'Links' },
        },
        options: {
          artifact: {
            title: 'Anwendungsarchiv',
            description: 'Das Jar oder die Distribution, die dieser Service ausführt.',
          },
          ports: {
            title: 'Ports',
            description: 'Der Port, auf dem die Anwendung läuft.',
          },
          'ports.port': { title: 'Port' },
          'ports.protocol': { title: 'Protokoll' },
          'ports.public': {
            title: 'Öffentlich',
            description:
              'Diesen Port unter dem Namen des Services öffentlich ausliefern. Ein Service hat einen öffentlichen Port oder keinen, und nur ein HTTP-Port kann öffentlich sein.',
          },
          structuredLogging: {
            title: 'Strukturiertes Logging aktivieren',
            description:
              'Das Anwendungslog als ECS-JSON statt als Text schreiben, damit jeder Eintrag Log-Level, Logger und Stacktrace als eigene Felder erhält.',
          },
          metrics: {
            title: 'JVM-Metriken',
            description:
              'Exportiert, was die Java Virtual Machine tut - Heap, Garbage Collection, Threads und Klassen.',
            choices: { jmx_exporter: 'Prometheus JMX Exporter' },
          },
          environment: {
            title: 'Umgebungsvariablen',
            description: 'Variablen, mit denen die Anwendung startet, etwa SPRING_PROFILES_ACTIVE.',
            keyLabel: 'Name',
            valueLabel: 'Wert',
          },
          links: {
            title: 'Links',
            description:
              'Services, deren Verbindungsdaten diese Anwendung als Umgebungsvariablen erhält.',
          },
        },
      },
      'postgresql-standalone': {
        create: { description: 'Verwaltete PostgreSQL-Services, Backups inklusive' },
        steps: {
          general: { title: 'Allgemein' },
          instance: {
            title: 'Instanz',
            description: 'Version der PostgreSQL-Instanz',
          },
        },
        containers: {
          general: { title: 'Allgemein' },
          contents: {
            title: 'Datenbanken',
            description: 'Datenbanken und Datenbankbenutzer dieser Instanz.',
          },
          backups: {
            title: 'Backups',
            description:
              'Die Instanz wird automatisch in verschlüsselten Object Storage gesichert.',
          },
        },
        options: {
          version: { title: 'Version', description: 'Die PostgreSQL-Version.' },
          databases: {
            title: 'Datenbanken',
            description:
              'Jede Datenbank gehört einer Rolle mit demselben Namen. Eine hier entfernte Datenbank bleibt auf der Instanz, bis sie manuell gelöscht wird.',
          },
          'databases.users': {
            title: 'Datenbankbenutzer',
            description:
              'Die Datenbankbenutzer, die sich mit dieser Datenbank verbinden dürfen. Für jede Datenbank wird außerdem immer automatisch ein Admin-Benutzer erstellt.',
          },
          'databases.users.admin': {
            title: 'Admin',
            description: 'Darf Tabellen erstellen und löschen sowie alle lesen und schreiben.',
          },
          'databases.users.read': { title: 'Lesen', description: 'Darf alle Tabellen lesen.' },
          'databases.users.write': {
            title: 'Schreiben',
            description: 'Darf Zeilen einfügen, ändern und löschen.',
          },
          backupRetentionDays: {
            title: 'Wiederherstellungsfenster (Tage)',
            description: 'Wie weit die Backups dieser Instanz zurückreichen, in Tagen.',
          },
        },
      },
      'php-fpm': {
        create: { description: 'PHP-Anwendungen, bereitgestellt mit PHP-FPM' },
        steps: {
          general: { title: 'Allgemein' },
          runtime: { title: 'Laufzeit', description: 'Die PHP-Version des Services' },
        },
        containers: { general: { title: 'Allgemein' } },
        options: {
          version: { title: 'Version', description: 'Die PHP-Version.' },
        },
      },
      'keycloak-standalone': {
        create: { description: 'Verwaltetes Keycloak für Identitäts- und Zugriffsmanagement' },
        steps: { general: { title: 'Allgemein' } },
        containers: { general: { title: 'Allgemein' } },
      },
    },
    editor: {
      pageTitle: '{name} bearbeiten',
      back: 'Zurück zur Übersicht',
      failed: 'Der Service konnte nicht aktualisiert werden.',
    },
    exports: {
      action: 'Takeout erstellen',
      description:
        'Nehmen Sie die Daten als ZIP-Archiv mit. Das Erstellen dauert eine Weile und das Archiv wird nach einigen Tagen gelöscht.',
      fromEnvironment: 'Aus Environment',
      pendingHint: 'Es läuft bereits ein Takeout.',
      errorText: 'Die Takeouts konnten nicht geladen werden.',
      emptyText: 'Noch keine Takeouts.',
      column: {
        export: 'Takeout',
        size: 'Größe',
        expires: 'Läuft ab',
      },
      download: 'Herunterladen',
      createFailed: 'Der Takeout konnte nicht gestartet werden.',
      downloadFailed: 'Das Archiv konnte nicht heruntergeladen werden.',
      notFinished: 'Der Takeout ist noch nicht fertig.',
      gone: 'Das Archiv ist abgelaufen und nicht mehr verfügbar.',
      notFound: 'Der Takeout existiert nicht mehr.',
    },
    metrics: {
      window: 'Zeitfenster',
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
      noReadings: 'Dieser Server hat noch keine Metriken gemeldet.',
      markers: {
        label: 'v{version}',
        tooltip: 'v{version} ausgerollt um {time}',
      },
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
      action: 'Ausrollen...',
      toEnvironment: 'In Environment',
      title: '{service} in {environment} ausrollen',
      intro: 'Das rollt Version {version} aus; diese Version läuft danach im Environment.',
      errorText: 'Die Environments konnten nicht geladen werden.',
      emptyText: 'Es gibt keine Environments, in die ausgerollt werden kann.',
      upToDate: 'aktuell',
      first: 'erstes Deployment',
      deleting: 'wird gelöscht',
      serverTypesError: 'Die Servertypen konnten nicht geladen werden.',
      serverTypeHint:
        'Der Service lief hier noch nie, dieses Deployment erstellt also seinen Server.',
      chooseServerType: 'Servertyp auswählen',
      submit: 'Version {version} ausrollen',
      submitting: 'Wird ausgerollt...',
      deployed: 'Version {version} ist auf dem Weg in das Environment {environment}.',
      failed: 'Der Service konnte nicht ausgerollt werden.',
      allDeployments: 'Zu den Deployments',
    },
    rotateSecrets: {
      action: 'Secrets rotieren...',
      inEnvironment: 'In Environment',
      errorText: 'Die Environments konnten nicht geladen werden.',
      title: 'Secrets von {service} in {environment} rotieren',
      intro: 'Das erstellt jedes Secret neu, das der Service in diesem Environment hat.',
      warningOnDeploy:
        'Alles, was sich mit den aktuellen Anmeldedaten verbindet, funktioniert weiter, bis Sie die neue Version ausrollen.',
      warningImmediate:
        'Die aktuellen Deployment-Anmeldedaten funktionieren sofort nicht mehr. Aktualisieren Sie das Deployment-Ziel in Ihrer Site-Konfiguration, bevor Sie erneut deployen.',
      neverDeployed: 'hier nie ausgerollt',
      notRunning: 'läuft nicht',
      emptyText: 'Es gibt keine Environments, in denen Secrets rotiert werden können.',
      submit: 'Secrets rotieren',
      submitting: 'Wird rotiert...',
      rotated: 'Die Secrets von {environment} wurden rotiert.',
      deployHint:
        'Was dort läuft, verwendet weiterhin die Secrets, mit denen es ausgerollt wurde. Rollen Sie die neue Version aus, um die neuen Secrets zu verwenden.',
      failed: 'Die Secrets konnten nicht rotiert werden.',
    },
    delete: {
      title: '{service} löschen',
      intro:
        'Entfernt den Service aus Ihrem Konto. Sie können einen Service erst löschen, wenn jedes Deployment gelöscht ist und seine Server entfernt sind.',
      failed: 'Der Service konnte nicht gelöscht werden.',
    },
    view: {
      subtitle:
        'Ein Service beschreibt, was Sie betreiben. Rollen Sie eine Version davon in ein Environment aus, um ihn online zu bringen.',
      errorText: 'Der Service konnte nicht geladen werden.',
      notFound: 'Service nicht gefunden.',
      edit: 'Bearbeiten',
      history: 'Ältere Version',
      actions: 'Service-Aktionen',
      help: help({
        summary:
          'Ein Service ist das, was Sie betreiben. Seine Konfiguration ist versioniert, und jedes Environment führt eine Version davon aus.',
        body: [
          'Bearbeiten ändert die Konfiguration und speichert sie als neue Version; Änderungen gelten erst, wenn Sie diese Version ausrollen. Ausrollen bringt eine Version in ein Environment.',
          'Die Tabs hängen vom Service-Typ ab: Eine Website zeigt die Zugriffe, eine PostgreSQL-Instanz hat Backups, ein Service auf eigenem Server hat Logs und einen Tunnel.',
        ],
        terms: ['service', 'serviceType', 'deployment', 'environment', 'link'],
      }),
      tabHelp: {
        configuration: help({
          summary:
            'Die Konfiguration der Version, die diese Seite zeigt, so wie sie gespeichert wurde.',
          body: [
            'Das ist, was ein Deployment dieser Version ausrollt. Um etwas zu ändern, verwenden Sie Bearbeiten; das speichert eine neue Version und lässt diese, wie sie ist.',
          ],
          terms: ['service', 'deployment'],
        }),
        publish: help({
          summary: 'Wie Sie Inhalte für eine statische Website veröffentlichen.',
          body: [
            'Wählen Sie das Environment aus, tragen Sie das hier gezeigte Deployment-Ziel in Ihre Site-Konfiguration ein und veröffentlichen Sie mit `hugo deploy`, mit den Anmeldedaten dieses Environments. Jeder S3-Client funktioniert auf dieselbe Weise.',
          ],
          terms: ['environment', 'domain'],
        }),
        endpoints: help({
          summary: 'Wo dieser Service im ausgewählten Environment erreichbar ist.',
          body: [
            'Eine PostgreSQL-Instanz zeigt Host, Port und Anmeldedaten. Eine Anwendung und eine Website antworten mit den Adressen, unter denen sie erreicht werden können. Ein Service, der noch nirgends läuft, hat keine Endpunkte.',
          ],
          terms: ['environment', 'domain'],
        }),
        connect: help({
          summary:
            'Verbinden Sie sich von Ihrem lokalen Rechner aus mit dem Server dieses Services, mit blcks-cli.',
          body: [
            'Der Befehl öffnet einen Tunnel zu einem Port, den der Service im ausgewählten Environment exportiert.',
          ],
          terms: ['server', 'environment'],
        }),
        logs: help({
          summary:
            'Die Logs, die der Server dieses Services im ausgewählten Environment geschrieben hat, neueste zuletzt.',
          body: [
            'Der Tab zeigt die Logs der letzten sieben Tage und zeigt neue Zeilen an, sobald sie geschrieben werden.',
          ],
          terms: ['server', 'environment'],
        }),
        metrics: help({
          summary: 'Metriken dieses Services im ausgewählten Environment, über ein Zeitfenster.',
          body: [
            'Ein Service auf einem Server zeigt die Metriken dieses Servers: CPU, Arbeitsspeicher, Festplatte und bei einem Java-Service die JVM. Eine Website zeigt stattdessen ihre Zugriffe. Wählen Sie das Environment und das Zeitfenster oben aus.',
            'Eine gestrichelte Linie über die Diagramme markiert ein Deployment im Zeitfenster.',
          ],
          terms: ['server', 'environment'],
        }),
        backups: help({
          summary: 'Die Backups, die diese PostgreSQL-Instanz erstellt hat.',
          body: [
            'Das erste Backup entsteht am Ende eines Deployments, spätere nach Zeitplan. Ein Backup gehört zu dem Environment, in dem es entstand, deshalb ändert sich die Liste mit dem ausgewählten Environment.',
          ],
          terms: ['environment', 'server'],
        }),
        exports: help({
          summary:
            'Nehmen Sie die Daten, die dieser Service in einem Environment hat, als ZIP-Archiv mit.',
          body: [
            'Wählen Sie das Environment im Menü der Takeout-Schaltfläche aus. Ein Takeout wird im Hintergrund vorbereitet und kann eine Weile dauern. Das Archiv wird einige Tage aufbewahrt und dann gelöscht, laden Sie es also bald nach der Fertigstellung herunter.',
          ],
          terms: ['environment', 'deployment'],
        }),
        activityLog: help({
          summary: 'Was sich an diesem Service und an jedem seiner Deployments geändert hat.',
          body: ['Wählen Sie ein Environment aus, um nur die Einträge eines Deployments zu lesen.'],
          terms: ['service', 'deployment', 'provisionerStatus'],
        }),
      },
      artifact: {
        sha256: 'SHA-256',
        errorText: 'Die hochgeladenen Dateien konnten nicht geladen werden.',
      },
      link: {
        unknownService: 'unbekannter Service',
        errorText: 'Die verlinkten Services konnten nicht geladen werden.',
      },
    },
  },
  dynamicForm: {
    addItem: '{title} hinzufügen',
    noEntries: 'Noch keine Einträge.',
    noCustomControl: 'Dieses Feld kann nicht angezeigt werden.',
    invalidItem: 'Unvollständig - entfernen Sie den Eintrag oder fügen Sie ihn erneut hinzu.',
    atMaxItems: 'Es können nicht mehr als {count} hinzugefügt werden.',
    belowMinItems: 'Mindestens {count} müssen in der Liste sein, bevor gespeichert werden kann.',
    removeEntry: 'Eintrag entfernen',
    needsService: 'Verfügbar, sobald der Service erstellt ist.',
    artifact: {
      empty: 'Noch nichts hochgeladen.',
      loadFailed: 'Die hochgeladenen Dateien konnten nicht geladen werden.',
      upload: 'Datei hochladen',
      uploading: 'Wird hochgeladen...',
      uploadFailed: 'Die Datei konnte nicht hochgeladen werden.',
      generation: 'Upload {generation}',
      tooLarge: 'Die Datei ist größer als {size}.',
      wrongType: 'Nur diese Dateitypen können hochgeladen werden: {accept}.',
    },
    entityList: {
      noSource: 'Diese Liste kann nicht angezeigt werden.',
      loadFailed: '{label} konnten nicht geladen werden.',
    },
    environmentEntityList: {
      pickEntity: 'Eintrag auswählen...',
      pickEnvironment: 'Environment auswählen...',
      loadFailed: 'Die Einträge konnten nicht geladen werden.',
    },
    typedKeyValue: {
      allKeysUsed: 'Jeder Schlüssel ist bereits gesetzt.',
    },
    serviceLink: {
      empty: 'Noch keine Links.',
      add: 'Link hinzufügen',
      remove: 'Link entfernen',
      pickService: 'Service auswählen...',
      groups: 'Variablen',
      groupsHint: 'Wählen Sie die Variablengruppen aus, die die Anwendung erhält.',
      noGroups: 'Dieser Service bietet keine Variablen an.',
      loadFailed: 'Die Services konnten nicht geladen werden.',
      groupsFailed: 'Die Variablen dieses Services konnten nicht geladen werden.',
      secret: 'geheim',
      confirm: 'Verlinken',
      noneToLink: 'Es gibt noch keinen {types}-Service zum Verlinken. Erstellen Sie zuerst einen.',
      allLinked: 'Jeder Service, der verlinkt werden kann, ist bereits verlinkt.',
      required: 'Wählen Sie einen Service und mindestens eine Variablengruppe aus.',
    },
  },
};
