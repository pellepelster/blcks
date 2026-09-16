import { help } from './help-text';
import { plural } from './message-format';
import type { Messages } from './messages.en';

/**
 * The German catalog. The `: Messages` annotation makes a missing or misspelled key fail the build,
 * so keep it. Nouns are capitalized, and `Server` is invariant in the plural, so both forms are
 * spelled out rather than left to the `other` fallback.
 *
 * The reader is addressed formally (`Sie`, `Ihr`), never with `du`. Infrastructure terms stay
 * English - Service, Deployment, Domain, Page, Link, Secret, Backup, Request. The tenant's own
 * account is `Konto`. To deploy is `ausrollen`; a deployment stays `Deployment`.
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
    save: 'Speichern',
    saving: 'Wird gespeichert…',
    creating: 'Wird erstellt…',
    select: 'Auswählen…',
    back: 'Zurück',
    continue: 'Weiter',
    refresh: 'Aktualisieren',
    checking: 'Wird geprüft…',
    deleteAction: 'Löschen…',
    delete: 'Löschen',
    deleting: 'Wird gelöscht…',
    removing: 'Wird entfernt…',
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
      value: 'Wert',
      created: 'Erstellt',
      updated: 'Aktualisiert',
      version: 'Version',
      environment: 'Umgebung',
      environments: 'Umgebungen',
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
      exports: 'Exporte',
      activityLog: 'Protokoll',
    },
    endpoints: {
      errorText: 'Die Endpunkte konnten nicht geladen werden.',
    },
    deployedIn: 'Ausgerollt in',
    notDeployed: 'Noch nirgends ausgerollt.',
    notDeployedAnywhere:
      'Noch nirgends ausgerollt. Rollen Sie zuerst eine Version in eine Umgebung aus.',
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
    serviceTitle: '{type}-Service {name} Version {version}',
    serviceListTitle: '{type}-Services',
    serviceType: {
      'java-spring': 'Java Spring',
      'postgresql-standalone': 'PostgreSQL',
      pages: 'Pages',
    },
    // Phrased as availability, to match the Verfügbarkeit column heading.
    healthValue: {
      healthy: 'verfügbar',
      not_checked: 'nicht geprüft',
      unhealthy: 'nicht verfügbar',
      unknown: 'unbekannt',
      OK: 'OK',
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
        title: 'Umgebung',
        text: 'Eine Stufe, in der Ihre Services laufen. Eine Umgebung hat eigene Server, Secrets, Backups und Logs.',
      },
      service: {
        title: 'Service',
        text: 'Das, was Sie betreiben: eine Anwendung, eine statische Website, eine Datenbank oder etwas anderes. Ein Service hat einen Typ und eine versionierte Konfiguration.',
      },
      serviceType: {
        title: 'Service-Typ',
        text: 'Die Art eines Services: Pages für statische Websites, Java Spring für Spring-Boot-Anwendungen, PostgreSQL für Datenbanken. Der Typ bestimmt, welche Funktionen ein Service hat.',
      },
      link: {
        title: 'Link',
        text: 'Eine Verbindung von einem Service zu einem anderen Service Ihres Kontos. Der verlinkende Service erhält Umgebungsvariablen vom Ziel.',
      },
      deployment: {
        title: 'Deployment',
        text: 'Ein Rollout einer Version eines Services in eine Umgebung. Ein neueres Deployment ersetzt das ältere.',
      },
      activeDeployment: {
        title: 'Aktives Deployment',
        text: 'Das neueste Deployment eines Services.',
      },
      serviceEnvironment: {
        title: 'Service-Umgebung',
        text: 'Ein Service, wie er in einer Umgebung existiert. Sie bewahrt, was über Deployments hinweg gleich bleibt: auf welchen Maschinen der Service läuft und seine Secrets dort.',
      },
      server: {
        title: 'Server',
        text: 'Eine virtuelle oder physische Maschine bei einem Anbieter. Das erste Deployment eines Services in eine Umgebung legt seinen Server an, und das Löschen des Deployments entfernt ihn wieder.',
      },
      serverType: {
        title: 'Servertyp',
        text: 'Die Größe einer Maschine: CPUs, Arbeitsspeicher und Festplatte. Sie wählen ihn aus, wenn ein Deployment eine neue Maschine mitbringt.',
      },
      domain: {
        title: 'Domain',
        text: 'Eine Ihrer eigenen Adressen. Eine Domain verweist auf einen Service in einer Umgebung.',
      },
      sbom: {
        title: 'SBOM',
        text: 'Die Liste der Software, die eine Maschine installiert hat. Die Maschine scannt sich selbst, nachdem sie Updates installiert hat.',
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
    environments: 'Umgebungen',
    activityLog: 'Protokoll',
    cli: 'CLI',
    logout: 'Abmelden',
  },
  landing: {
    register: 'Registrieren',
    registerTitle: 'Konto erstellen',
    registerText:
      'Managed Services ohne das ganze Drumherum - mit einem Menschen, wenn Sie einen brauchen. Veröffentlichen Sie statische Websites mit einem einzigen hugo deploy, starten Sie verwaltete PostgreSQL-Datenbanken oder bringen Sie eigene Workloads mit - auf Ihren eigenen Domains mit automatischem HTTPS. Backups, Monitoring und Updates sind immer inklusive, und Ihre Daten gehören Ihnen: Exportieren Sie jederzeit alles und gehen Sie, wann immer Sie wollen. Erstellen Sie ein kostenloses Konto und bringen Sie Ihren ersten Service in wenigen Minuten online.',
    login: 'Anmelden',
    loginTitle: 'Willkommen zurück',
    loginText: 'Melden Sie sich an, wenn Sie bereits ein Konto haben.',
  },
  home: {
    title: 'Konto',
    tenantTitle: 'Konto {name}',
    subtitle:
      'Beginnen Sie mit einem Service, den Sie betreiben wollen. Legen Sie eine Umgebung an, in der er läuft. Ein Deployment bringt dann eine Version dieses Services in die Umgebung und hält sie in Betrieb.',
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
    resent: 'Der Aktivierungslink ist unterwegs.',
    resendFailed: 'Die E-Mail konnte nicht angefordert werden.',
    name: 'Name',
    nameHint:
      'Der Name bestimmt die Adresse aller Services, die keine Ihrer eigenen Domains verwenden:',
    email: 'E-Mail',
    submit: 'Registrieren',
    submitting: 'Wird gesendet…',
    back: 'Zurück zur Startseite',
    failed: 'Die Registrierung ist fehlgeschlagen.',
  },
  activityLog: {
    list: {
      title: 'Protokoll',
      subtitle:
        'Alles, was in diesem Konto passiert ist, neueste zuerst. Prüfen Sie hier, was ein Deployment getan hat oder wann etwas schiefging.',
      errorText: 'Das Protokoll konnte nicht geladen werden.',
      emptyText: 'Noch keine Aktivitäten.',
      column: {
        severity: 'Schweregrad',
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
    subtitle: 'Das Kommandozeilenwerkzeug für Solidblocks',
    intro:
      'Mit der CLI arbeiten Sie auf der Kommandozeile mit Solidblocks. Laden Sie die Datei für Ihre Maschine herunter, installieren Sie sie und melden Sie sich damit an.',
    archLabel: 'Architektur',
    platformLabel: 'Betriebssystem',
    downloadHint: 'Laden Sie die Datei für Ihre Maschine herunter:',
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
      count: plural({ one: '{count} Umgebung', other: '{count} Umgebungen' }),
    },
    list: {
      title: 'Umgebungen',
      subtitle:
        'In einer Umgebung laufen Ihre Services. Mit mehreren Umgebungen unterstützen Sie Ihren Softwareentwicklungsprozess. Jede Umgebung hat ihre eigenen Server, Backups, Secrets und Logs.',
      action: 'Umgebung hinzufügen',
      errorText: 'Die Umgebungen konnten nicht geladen werden.',
      emptyText: 'Noch keine Umgebungen.',
      column: {
        resourceId: 'Resource ID',
      },
    },
    add: {
      title: 'Umgebung hinzufügen',
      label: 'Name der Umgebung',
      description:
        'Kleinbuchstaben, Ziffern und Bindestriche, beginnend mit einem Buchstaben. Der Name kann später nicht geändert werden.',
      submit: 'Umgebung hinzufügen',
      submitting: 'Wird hinzugefügt…',
      invalidFormat:
        'Muss mit einem Buchstaben beginnen und darf nur Kleinbuchstaben, Ziffern und Bindestriche enthalten.',
      failed: 'Die Umgebung konnte nicht hinzugefügt werden.',
      help: help({
        summary:
          'Der Name kennzeichnet die Umgebung in der Konsole, in der CLI und in den Namen ihrer Maschinen.',
        body: [
          'Verwenden Sie ein kurzes Wort, das sagt, wofür die Umgebung da ist, etwa staging oder production.',
        ],
        terms: ['environment'],
      }),
    },
    view: {
      subtitle:
        'Eine Umgebung mit eigenen Servern, Backups, Secrets und Logs. Unten sehen Sie, was in sie ausgerollt ist und auf welchen Servern es läuft.',
      errorText: 'Die Umgebung konnte nicht geladen werden.',
      help: help({
        summary:
          'Eine Umgebung ist ein Ort, an dem Ihre Services laufen, mit eigenen Servern, Secrets, Backups und Logs.',
        body: [
          'Ihr Konto beginnt mit einer Standardumgebung. Fügen Sie weitere hinzu, um Dinge zu trennen, zum Beispiel eine Staging- und eine Produktionsumgebung. Sie legen nur den Namen fest; die Schlüssel, die Zertifizierungsstellen und der Backup-Bucket kommen mit.',
          'Ein Service gelangt über ein Deployment in eine Umgebung. Das erste Deployment eines Services in eine Umgebung bringt einen Server mit, und das Löschen des Deployments entfernt ihn wieder.',
        ],
        terms: ['environment', 'deployment', 'server'],
      }),
      tab: {
        activeDeployments: 'Aktive Deployments',
      },
      tabHelp: {
        activeDeployments: help({
          summary: 'Die Server dieser Umgebung und die Services, die auf jedem von ihnen laufen.',
          body: [
            'Ein Server ohne Service bleibt in der Liste, weil er weiterhin zur Umgebung gehört. Ein Service ohne eigene Maschine, etwa eine statische Website, steht unter den Maschinen.',
          ],
          terms: ['activeDeployment', 'server'],
        }),
      },
      activeDeployments: {
        description:
          'Die Maschinen dieser Umgebung und die Services, die auf jeder von ihnen laufen. Eine ' +
          'Maschine ohne Service bleibt in der Liste, weil sie weiterhin zur Umgebung gehört.',
        errorText: 'Was in der Umgebung läuft, konnte nicht geladen werden.',
        emptyText:
          'In dieser Umgebung läuft noch nichts. Das erste Deployment eines Services in sie bringt einen Server mit.',
        noDeployments: 'Nichts ausgerollt',
        withoutServer: 'Ohne Server',
        withoutServerHint:
          'Diese Services werden über Solidblocks ausgeliefert und laufen auf keiner eigenen Maschine.',
      },
    },
  },
  deployments: {
    delete: {
      title: '{service} aus {environment} löschen',
      intro:
        'Das entfernt den Service aus der Umgebung und zerstört die Maschine, auf der er läuft. Das Entfernen läuft im Hintergrund und wird bis zum Ende als „wird gelöscht“ angezeigt.',
      failed: 'Das Deployment konnte nicht gelöscht werden.',
      deleting: 'wird gelöscht',
      deleted: 'gelöscht',
    },
    view: {
      subtitle:
        'Eine Version eines Services, die in einer Umgebung läuft. Diese Seite zeigt, wie es ihr geht und auf welcher Maschine sie läuft.',
      errorText: 'Das Deployment konnte nicht geladen werden.',
      help: help({
        summary: 'Ein Deployment ist eine Version eines Services, ausgerollt in eine Umgebung.',
        body: [
          'Die Übersicht zeigt, welche Version läuft, was Solidblocks gerade mit ihr tut und ob sie antwortet. Ein neueres Deployment desselben Services in dieselbe Umgebung ersetzt dieses.',
          'Löschen entfernt den Service aus der Umgebung: Das Deployment wird von seiner Maschine genommen, und die Maschine geht mit. Der Service selbst und seine Konfiguration bleiben, und Sie können ihn erneut ausrollen.',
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
          summary: 'Wie Sie Inhalte in den Bucket dieser Umgebung veröffentlichen.',
          body: [
            'Tragen Sie das hier gezeigte Deployment-Ziel in Ihre Site-Konfiguration ein und veröffentlichen Sie mit hugo deploy, mit den Zugangsdaten dieser Umgebung. Jeder S3-Client funktioniert auf dieselbe Weise.',
          ],
          terms: ['deployment', 'domain'],
        }),
        logs: help({
          summary:
            'Die Logzeilen, die die Maschine dieses Deployments geschrieben hat, neueste zuletzt.',
          body: [
            'Der Tab liest die letzten sieben Tage und folgt neuen Zeilen, solange er offen ist.',
          ],
          terms: ['deployment', 'server'],
        }),
        metrics: help({
          summary: 'Messwerte dieses Deployments über ein Zeitfenster.',
          body: [
            'Ein Service auf eigener Maschine zeigt die Messwerte dieser Maschine: CPU, Arbeitsspeicher, Festplatte und bei einem Java-Service die JVM. Eine Website zeigt stattdessen den Datenverkehr der Umgebung. Wählen Sie das Zeitfenster oben aus.',
            'Eine gestrichelte Linie über die Diagramme markiert ein Deployment im Zeitfenster. Die Zeile über den Diagrammen nennt jedes und verlinkt es.',
          ],
          terms: ['deployment', 'server'],
        }),
        endpoints: help({
          summary: 'Wie dieses Deployment erreichbar ist.',
          body: [
            'Eine Datenbank antwortet mit Host, Port und Konto. Eine Anwendung und eine Website antworten mit den Adressen, unter denen sie ausgeliefert werden.',
          ],
          terms: ['deployment', 'domain'],
        }),
        connect: help({
          summary:
            'Erreichen Sie die Maschine dieses Deployments mit der Solidblocks-CLI von Ihrem eigenen Rechner aus.',
          body: ['Der Befehl öffnet einen Tunnel zu einem Port, den der Service exportiert.'],
          terms: ['deployment', 'server'],
        }),
        backups: help({
          summary: 'Die Backups der Datenbank dieses Deployments.',
          body: ['Das erste Backup entsteht am Ende des Deployments, spätere nach Zeitplan.'],
          terms: ['deployment', 'environment'],
        }),
        exports: help({
          summary: 'Nehmen Sie die Daten dieses Deployments als ZIP-Archiv mit.',
          body: [
            'Ein Export wird im Hintergrund vorbereitet und kann eine Weile dauern. Das Archiv wird einige Tage aufbewahrt und dann gelöscht, laden Sie es also bald nach der Fertigstellung herunter.',
          ],
          terms: ['deployment'],
        }),
        activityLog: help({
          summary: 'Was Solidblocks mit diesem Deployment getan hat, neueste zuerst.',
          body: [
            'Jeder Abgleichlauf schreibt hierher: was er geändert hat, was er nicht ändern konnte und warum.',
          ],
          terms: ['deployment', 'provisionerStatus'],
        }),
      },
      logs: {
        errorText: 'Die Logs konnten nicht geladen werden.',
        emptyText: 'Keine Logzeilen in den letzten 7 Tagen.',
        searchPlaceholder: 'Nachrichten durchsuchen…',
        live: 'Live',
        deploymentOnly: 'Nur dieses Deployment',
        column: {
          level: 'Level',
          message: 'Nachricht',
        },
      },
    },
    listOverview: {
      subtitle: 'Ihre Services, wie sie gerade laufen, eine Version je Umgebung',
      count: plural({ one: '{count} Deployment', other: '{count} Deployments' }),
    },
    list: {
      title: 'Deployments',
      subtitle:
        'Das läuft gerade. Ein Deployment ist ein Rollout eines Services in eine Umgebung. Es hält die Konfigurationsversion, die Sie ausgerollt haben, und legt die Maschine an, auf der sie läuft. Rollen Sie eine neuere Version desselben Services aus, um es zu ersetzen.',
      errorText: 'Die Deployments konnten nicht geladen werden.',
      emptyText: 'Noch keine Deployments. Erstellen Sie Ihr erstes.',
      action: 'Neues Deployment',
    },
    wizard: {
      title: 'Neues Deployment',
      subtitle:
        'Wählen Sie einen Service und eine Umgebung aus, und Solidblocks rollt ihn für Sie aus.',
      errorText: 'Die Deployment-Optionen konnten nicht geladen werden.',
      selectService: 'Service auswählen',
      noServices: 'Keine Services vorhanden. Erstellen Sie zuerst einen Service.',
      selectVersion: 'Version auswählen',
      loadingVersions: 'Versionen werden geladen…',
      versionsErrorText: 'Die Versionen dieses Services konnten nicht geladen werden.',
      noVersions:
        'Für diesen Service sind keine Konfigurationsversionen gespeichert - seine aktuelle Konfiguration wird ausgerollt.',
      selectEnvironment: 'Umgebung auswählen',
      noEnvironments: 'Keine Umgebungen vorhanden.',
      defaultEnvironment: 'Standard',
      selectServerType: 'Servertyp für den neuen Server auswählen',
      noServerTypes: 'Keine Servertypen vorhanden.',
      currentServer:
        'Dieser Service ist in dieser Umgebung bereits ausgerollt und bleibt auf seinem Server:',
      noServerAssigned: 'Dieses Deployment läuft ohne Server.',
      submit: 'Deployment erstellen',
      failed: 'Das Deployment konnte nicht erstellt werden.',
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle:
        'Hier verbinden Sie Ihre eigenen Domains. Fügen Sie eine Domain hinzu und richten Sie sie auf einen Service in einer Umgebung.',
      errorText: 'Die Domains konnten nicht geladen werden.',
      emptyText: 'Noch keine Domains. Erstellen Sie Ihre erste.',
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
      help: help({
        summary:
          'Eine Domain ist eine Ihrer eigenen Adressen, ausgeliefert von einem Service in einer Umgebung.',
        body: [
          'Fügen Sie die Domain hier hinzu und legen Sie dann bei Ihrem DNS-Anbieter die Einträge an, die der Tab Prüfen nennt. Solidblocks prüft die Einträge regelmäßig, und die Verfügbarkeit der Domain zeigt, ob sie korrekt sind.',
        ],
        terms: ['domain', 'service', 'environment', 'health'],
      }),
      tab: {
        verify: 'Prüfen',
      },
      tabHelp: {
        configuration: help({
          summary: 'Die Einstellungen der Domain.',
          body: [
            'Der Name kann nicht geändert werden: Eine Domain mit anderem Namen ist eine andere Domain mit eigenen Einträgen. Weitere Einstellungen hat eine Domain noch nicht.',
          ],
          terms: ['domain'],
        }),
        verify: help({
          summary: 'Die DNS-Einträge, die die Domain braucht, und ob Ihr DNS-Anbieter sie hat.',
          body: [
            'Legen Sie jeden Eintrag genau wie gezeigt an. Ein Eintrag ist OK, wenn er übereinstimmt, fehlt, wenn es keinen gibt, und abweichend, wenn er woandershin zeigt.',
          ],
          terms: ['domain', 'health'],
        }),
      },
    },
    add: {
      title: 'Domain hinzufügen',
      label: 'Domainname',
      description:
        'Ein vollständig qualifizierter Domainname, z. B. example.com. Er kann später nicht geändert werden.',
      submit: 'Domain hinzufügen',
      submitting: 'Wird hinzugefügt…',
      invalidFormat: 'Muss ein Domainname wie „example.com“ sein.',
      failed: 'Die Domain konnte nicht hinzugefügt werden.',
      help: help({
        summary:
          'Der vollständige Name der Domain, die Ihnen gehört, so wie Sie ihn in einen Browser eingeben würden.',
        body: [
          'Schreiben Sie den Namen ohne Protokoll und ohne Pfad: example.com oder www.example.com. Eine Subdomain ist hier eine eigene Domain.',
          'Solidblocks registriert keine Domains. Die Domain muss bei Ihrem DNS-Anbieter existieren, bevor ihre Einträge geprüft werden können.',
        ],
        terms: ['domain'],
      }),
    },
    delete: {
      title: '{domain} löschen',
      intro:
        'Das entfernt die Domain aus Ihrem Konto. Services bleiben unverändert, aber unter dieser Adresse wird nichts mehr ausgeliefert.',
      name: 'Der Name wird wieder frei, und danach kann ihn jeder registrieren. Fügen Sie ihn erneut hinzu, um ihn zurückzubekommen, sofern er noch frei ist.',
      failed: 'Die Domain konnte nicht gelöscht werden.',
    },
    configuration: {
      immutable: 'Der Domainname kann nicht geändert werden.',
    },
    verify: {
      errorText: 'Der Prüfstand konnte nicht geladen werden.',
      title: 'Prüfung',
      hint: 'Legen Sie diese DNS-Einträge für die Domain an. Solidblocks prüft sie regelmäßig erneut.',
      found: 'Gefunden',
      copyLabel: 'den Wert des {type}-Eintrags',
    },
  },
  javaSpring: {
    list: {
      subtitle:
        'Fügen Sie Java-Spring-Services hinzu und rollen Sie sie in eine Umgebung aus. Solidblocks bringt die Maschine mit und hält die Anwendung am Laufen.',
      errorText: 'Die Java-Spring-Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Java-Spring-Services. Erstellen Sie Ihren ersten.',
      action: 'Service hinzufügen',
    },
    view: {
      errorText: 'Der Java-Spring-Service konnte nicht geladen werden.',
    },
    endpoints: {
      noAddressText:
        'Noch keine Adresse. Machen Sie auf dem Tab Konfiguration einen Port öffentlich.',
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
      subtitle:
        'Ihre PostgreSQL-Datenbanken. Fügen Sie eine hinzu, um eine verwaltete Datenbank zu erstellen, und rollen Sie sie dann in eine Umgebung aus. Solidblocks kümmert sich um den Server, die Backups und die Updates.',
      errorText: 'Die PostgreSQL-Datenbanken konnten nicht geladen werden.',
      emptyText: 'Noch keine PostgreSQL-Datenbanken. Erstellen Sie Ihre erste.',
      action: 'Service hinzufügen',
    },
    view: {
      errorText: 'Die PostgreSQL-Datenbank konnte nicht geladen werden.',
    },
    backups: {
      errorText: 'Die Backups konnten nicht geladen werden.',
      notDeployed: 'Dieser Service ist hier nicht ausgerollt, es gibt also noch keine Backups.',
      emptyText: 'Noch kein Backup. Das erste wird kurz nach dem Ausrollen der Instanz erstellt.',
      deploying:
        'Diese Instanz wird noch ausgerollt. Ihr erstes Backup wird am Ende des Rollouts erstellt.',
      repositoryProblem:
        'Das Backup-Repository dieser Instanz kann nicht gelesen werden. Bitten Sie einen Operator, es zu prüfen.',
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
        size: 'Datenbank',
        repository: 'Gespeichert',
      },
    },
    endpoints: {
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
      noHost: 'Die Maschine in dieser Umgebung hat noch keine Adresse gemeldet.',
    },
  },
  pages: {
    list: {
      subtitle:
        'Fügen Sie eine Page hinzu, um eine statische Website zu veröffentlichen, und Solidblocks liefert sie mit HTTPS aus. Verbinden Sie eine Ihrer Domains, um sie unter Ihrer eigenen Adresse auszuliefern.',
      errorText: 'Die Pages konnten nicht geladen werden.',
      emptyText: 'Noch keine Pages. Erstellen Sie Ihre erste.',
      action: 'Page hinzufügen',
    },
    view: {
      errorText: 'Die Page konnte nicht geladen werden.',
    },
    endpoints: {
      notDeployedText:
        'Hier ist noch nichts ausgerollt, die Adresse antwortet also mit einer Wartungsseite.',
      noAddressText:
        'Noch keine Adresse. Verbinden Sie auf dem Tab Konfiguration eine Domain mit dieser Umgebung.',
      emptyText: 'Diese Page hat keine Umgebungen.',
    },
    metrics: {
      errorText: 'Die Metriken konnten nicht geladen werden.',
      emptyText: 'Keine Requests im gewählten Zeitraum.',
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
        chartLabel: 'Ausgelieferte Bytes je Zeitabschnitt',
      },
      agents: {
        title: 'Clients',
        chartLabel: 'Requests nach Client im gewählten Zeitraum',
        emptyText: 'Keine Client-Informationen für den gewählten Zeitraum.',
        historyTitle: 'Clients im Zeitverlauf',
        historyChartLabel: 'Requests je Client-Familie und Zeitabschnitt',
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
        'Veröffentlichen Sie diese Page mit hugo deploy, indem Sie dieses Deployment-Ziel in Ihre Site-Konfiguration aufnehmen:',
      commandHint: 'und veröffentlichen Sie dann mit den S3-Zugangsdaten der Page:',
      copyTarget: 'das Deployment-Ziel',
      copyCommand: 'den Deploy-Befehl',
      secretKey: 'den Secret Key',
      credentialsErrorText: 'Die Publish-Keys konnten nicht geladen werden.',
      notDeployed:
        'Rollen Sie die Page zuerst in diese Umgebung aus. Die Publish-Keys werden mit dem ersten Deployment erstellt.',
    },
  },
  servers: {
    listOverview: {
      subtitle: 'die Maschinen, die für Ihre Deployments angelegt wurden',
      count: plural({ one: '{count} Server', other: '{count} Server' }),
    },
    list: {
      title: 'Server',
      subtitle:
        'Das sind die Maschinen, auf denen Ihre Deployments laufen. Das erste Deployment in eine Umgebung bringt seinen Server mit. Öffnen Sie einen Server, um zu sehen, was darauf läuft und wie es ihm geht.',
      errorText: 'Die Server konnten nicht geladen werden.',
      emptyText: 'Noch keine Server. Das erste Deployment eines Services legt einen an.',
      column: {
        providerType: 'Anbietertyp',
        cpu: 'CPU',
        memory: 'Arbeitsspeicher',
        disk: 'Festplatte',
        deployment: 'Deployment',
      },
    },
    view: {
      subtitle: 'Die Maschine, auf der ein Deployment läuft.',
      errorText: 'Der Server konnte nicht geladen werden.',
      help: help({
        summary: 'Ein Server ist eine Maschine bei einem Anbieter, angelegt für ein Deployment.',
        body: [
          'Die Übersicht nennt den Anbieter, den Servertyp und die Größe der Maschine. Solidblocks legt einen Server mit dem ersten Deployment eines Services in eine Umgebung an und entfernt ihn, wenn dieses Deployment gelöscht wird.',
          'Ein erneutes Deployment landet auf der Maschine, die der Service in dieser Umgebung schon hat.',
        ],
        terms: ['server', 'serverType', 'deployment', 'provisionerStatus', 'health'],
      }),
      tab: {
        sbom: 'SBOM',
      },
      tabHelp: {
        sbom: help({
          summary:
            'Die Software, die diese Maschine installiert hat, so wie ihr neuester Scan sie meldet.',
          body: [
            'Die Maschine scannt sich selbst, nachdem sie Updates installiert hat, und sendet die Liste an Solidblocks. Suchen Sie nach Paketname, Version oder Paket-URL, um zu erfahren, ob eine Maschine ein bestimmtes Paket hat.',
          ],
          terms: ['sbom', 'server'],
        }),
        activityLog: help({
          summary: 'Was Solidblocks mit dieser Maschine getan hat, neueste zuerst.',
          body: [
            'Jeder Abgleichlauf der Maschine schreibt hierher: das Anlegen, jede Aktualisierung ihrer Rollen und ihre Entfernung.',
          ],
          terms: ['server', 'provisionerStatus'],
        }),
      },
      sbom: {
        description:
          'Die Software, die diese Maschine installiert hat, so wie ihr neuester Scan sie meldet. ' +
          'Suchen Sie nach Paketname, Version oder Paket-URL.',
        searchPlaceholder: 'Pakete durchsuchen',
        errorText: 'Die Pakete konnten nicht geladen werden.',
        emptyText: 'Noch keine Pakete. Die Maschine hat bisher keinen Scan gemeldet.',
        emptySearchText: 'Kein Paket passt zu Ihrer Suche.',
        scanned: 'Gescannt',
        column: {
          name: 'Paket',
        },
      },
    },
  },
  services: {
    connect: {
      description:
        'Verbinden Sie sich von Ihrem eigenen Rechner mit diesem Service, mit der Solidblocks-CLI.',
      errorText: 'Die Verbindungsdaten konnten nicht geladen werden.',
      command: 'Führen Sie diesen Befehl aus',
      copyCommand: 'den Connect-Befehl',
      notConnectable:
        'Dieser Service-Typ wird über Solidblocks ausgeliefert und läuft auf keiner eigenen ' +
        'Maschine, es gibt also nichts, wohin ein Tunnel führen könnte.',
      ports: {
        title: 'Ports',
        one: 'Dieser Service exportiert genau einen Port für die CLI.',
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
          'Noch keine Geräte. Das erste `blcks-cli connect` meldet die Maschine an, auf der es läuft.',
        remove: 'Entfernen…',
        removeTitle: '{device} entfernen',
        removeIntro:
          'Das entfernt das Gerät aus Ihrem Konto. Es kann sich nicht mehr mit Ihren Services verbinden, sobald jede Maschine abgeglichen wurde.',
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
        'Ein Service beschreibt, was Sie betreiben wollen: eine Anwendung, eine statische Website oder eine Datenbank. Er hat noch keine eigene Maschine und keine eigene Adresse. Fügen Sie hier einen Service hinzu und rollen Sie ihn dann in eine Umgebung aus, um ihn online zu bringen.',
      errorText: 'Die Services konnten nicht geladen werden.',
      emptyText: 'Noch keine Services. Erstellen Sie Ihren ersten.',
      action: 'Service hinzufügen',
    },
    listOverview: {
      subtitle: 'was Sie betreiben: Anwendungen, statische Websites und Datenbanken',
      count: plural({ one: '{count} verwalteter Service', other: '{count} verwaltete Services' }),
    },
    wizard: {
      title: 'Neuen Service erstellen',
      subtitle:
        'Wählen Sie den Service-Typ aus, den Sie erstellen wollen. Die Details ergänzen Sie im nächsten Schritt.',
      errorText: 'Die Service-Konfiguration konnte nicht geladen werden.',
      submit: 'Service erstellen',
      validateFailed: 'Der Schritt konnte nicht geprüft werden.',
      failed: 'Der Service konnte nicht erstellt werden.',
    },
    configuration: {
      pages: {
        create: { description: 'Statische Websites, ausgeliefert auf Ihren eigenen Domains' },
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
          links: { title: 'Links' },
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
              'Diesen Port unter dem Namen des Services öffentlich ausliefern. Ein Service hat einen öffentlichen Port oder keinen, und nur ein HTTP-Port kann öffentlich sein.',
          },
          structuredLogging: {
            title: 'Strukturiertes Logging aktivieren',
            description:
              'Das Anwendungslog als ECS-JSON statt als Text schreiben, damit der Log-Speicher Level, Logger und Stacktrace als eigene Felder behält.',
          },
          metrics: {
            title: 'JVM-Metriken',
            description:
              'Exportiert, was die Java Virtual Machine tut - Heap, Garbage Collection, Threads und Klassen -, damit der Tab Metriken es zeichnen kann. Der Exporter läuft in der Anwendung und antwortet nur auf der Maschine selbst, wo allein der Shipper ihn liest.',
            choices: { jmx_exporter: 'Prometheus JMX Exporter' },
          },
          environment: {
            title: 'Umgebungsvariablen',
            description:
              'Variablen, mit denen die Anwendung startet, etwa SPRING_PROFILES_ACTIVE. Namen, die mit BLCKS_ beginnen, setzen die Links, JAVA_TOOL_OPTIONS setzen die JVM-Metriken.',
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
            description: 'Datenbanken und Benutzer dieser Instanz.',
          },
          backups: {
            title: 'Backups',
            description:
              'Die Instanz wird automatisch in verschlüsselten Objektspeicher gesichert.',
          },
        },
        options: {
          version: { title: 'Version', description: 'Die PostgreSQL-Hauptversion.' },
          databases: {
            title: 'Datenbanken',
            description:
              'Jede Datenbank gehört einer Rolle mit demselben Namen. Eine hier entfernte Datenbank bleibt auf der Instanz, bis sie manuell gelöscht wird. Eine Instanz hat höchstens 10 Datenbanken.',
          },
          'databases.users': {
            title: 'Benutzer',
            description:
              'Die Benutzer, die diese Datenbank erreichen dürfen. Für jede Datenbank wird immer automatisch ein eigener Benutzer angelegt.',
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
              'Wie weit eine Wiederherstellung dieser Instanz zurückreichen kann, in Tagen.',
          },
        },
      },
    },
    editor: {
      back: 'Zurück zur Übersicht',
      failed: 'Der Service konnte nicht aktualisiert werden.',
    },
    exports: {
      action: 'Neuer Export',
      description:
        'Exportieren Sie die Daten als ZIP-Archiv. Die Vorbereitung dauert eine Weile; das Archiv wird nach einigen Tagen gelöscht.',
      fromEnvironment: 'Aus Umgebung',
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
      noReadings: 'Diese Maschine hat noch keine Messwerte gemeldet.',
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
      action: 'Ausrollen…',
      toEnvironment: 'In Umgebung',
      title: '{service} in {environment} ausrollen',
      intro: 'Das rollt Version {version} aus; diese Version läuft danach in der Umgebung.',
      errorText: 'Die Umgebungen konnten nicht geladen werden.',
      emptyText: 'Es gibt keine Umgebungen, in die ausgerollt werden kann.',
      upToDate: 'aktuell',
      first: 'erstes Deployment',
      deleting: 'wird gelöscht',
      serverTypesError: 'Die Servertypen konnten nicht geladen werden.',
      serverTypeHint:
        'Der Service lief hier noch nie, dieses Deployment bringt also seine Maschine mit.',
      chooseServerType: 'Servertyp auswählen',
      submit: 'Version {version} ausrollen',
      submitting: 'Wird ausgerollt…',
      deployed: 'Version {version} ist auf dem Weg in die Umgebung {environment}.',
      failed: 'Der Service konnte nicht ausgerollt werden.',
      allDeployments: 'Zu den Deployments',
    },
    rotateSecrets: {
      action: 'Secrets rotieren…',
      inEnvironment: 'In Umgebung',
      title: 'Secrets von {service} in {environment} rotieren',
      intro: 'Das erzeugt jedes Secret neu, das der Service in dieser Umgebung hat.',
      warningOnDeploy:
        'Alles, was sich mit den aktuellen Zugangsdaten verbindet, funktioniert weiter, bis Sie die neue Version ausrollen.',
      warningImmediate:
        'Der aktuelle Publish-Key funktioniert sofort nicht mehr. Aktualisieren Sie das Deployment-Ziel in Ihrer Site-Konfiguration, bevor Sie erneut veröffentlichen.',
      neverDeployed: 'hier nie ausgerollt',
      notRunning: 'läuft nicht',
      emptyText: 'Es gibt keine Umgebungen, in denen Secrets rotiert werden können.',
      submit: 'Secrets rotieren',
      submitting: 'Wird rotiert…',
      rotated: 'Die Secrets von {environment} wurden rotiert. Version {version} enthält sie.',
      deployHint:
        'Was dort läuft, verwendet weiterhin die Secrets, mit denen es ausgerollt wurde. Rollen Sie die neue Version aus, um die neuen Secrets zu verwenden.',
      failed: 'Die Secrets konnten nicht rotiert werden.',
    },
    delete: {
      title: '{service} löschen',
      intro:
        'Das entfernt den Service aus Ihrem Konto. Das ist nur möglich, wenn kein Deployment des Services läuft oder gelöscht wird und seine Maschinen zerstört sind.',
      failed: 'Der Service konnte nicht gelöscht werden.',
    },
    view: {
      errorText: 'Der Service konnte nicht geladen werden.',
      notFound: 'Service nicht gefunden.',
      edit: 'Bearbeiten',
      history: 'Ältere Version',
      actions: 'Service-Aktionen',
      help: help({
        summary:
          'Ein Service ist der Workload, den Sie betreiben. Seine Konfiguration ist versioniert, und jede Umgebung führt eine Version davon aus.',
        body: [
          'Bearbeiten ändert die Konfiguration und speichert sie als neue Version; Änderungen gelten erst, wenn Sie diese Version ausrollen. Ausrollen bringt eine Version in eine Umgebung.',
          'Die Tabs hängen vom Service-Typ ab: Eine Website wird veröffentlicht, eine Datenbank hat Backups, ein Service auf eigener Maschine hat Logs und einen Tunnel. Ein Tab, der eine Umgebung liest, lässt Sie diese oben auswählen.',
          'Die Schaltfläche Ältere Version öffnet die Seite der Version vor dieser.',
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
          summary: 'Wie Sie Inhalte in den Bucket einer statischen Website veröffentlichen.',
          body: [
            'Wählen Sie die Umgebung aus, tragen Sie das hier gezeigte Deployment-Ziel in Ihre Site-Konfiguration ein und veröffentlichen Sie mit hugo deploy, mit den Zugangsdaten dieser Umgebung. Jeder S3-Client funktioniert auf dieselbe Weise.',
          ],
          terms: ['environment', 'domain'],
        }),
        endpoints: help({
          summary: 'Wo dieser Service in der ausgewählten Umgebung erreichbar ist.',
          body: [
            'Eine Datenbank antwortet mit Host, Port und Konto. Eine Anwendung und eine Website antworten mit den Adressen, unter denen sie ausgeliefert werden. Ein Service, der noch nirgends läuft, hat keine Endpunkte.',
          ],
          terms: ['environment', 'domain'],
        }),
        connect: help({
          summary:
            'Erreichen Sie die Maschine dieses Services mit der Solidblocks-CLI von Ihrem eigenen Rechner aus.',
          body: [
            'Der Befehl öffnet einen Tunnel zu einem Port, den der Service in der ausgewählten Umgebung exportiert. Das erste Verbinden meldet Ihren Rechner als Gerät an; die Geräte Ihres Kontos stehen unter dem Befehl und können hier entfernt werden.',
          ],
          terms: ['server', 'environment'],
        }),
        logs: help({
          summary:
            'Die Logzeilen, die die Maschine dieses Services in der ausgewählten Umgebung geschrieben hat, neueste zuletzt.',
          body: [
            'Der Tab liest die letzten sieben Tage und folgt neuen Zeilen, solange er offen ist. Mit der Schaltfläche Aktualisieren lesen Sie nach einem fehlgeschlagenen Lesen erneut.',
          ],
          terms: ['server', 'environment'],
        }),
        metrics: help({
          summary: 'Messwerte dieses Services in der ausgewählten Umgebung, über ein Zeitfenster.',
          body: [
            'Ein Service auf eigener Maschine zeigt die Messwerte dieser Maschine: CPU, Arbeitsspeicher, Festplatte und bei einem Java-Service die JVM. Eine Website zeigt stattdessen ihren Datenverkehr. Wählen Sie die Umgebung und das Zeitfenster oben aus.',
            'Eine gestrichelte Linie über die Diagramme markiert ein Deployment im Zeitfenster. Die Zeile über den Diagrammen nennt jedes und verlinkt es.',
          ],
          terms: ['server', 'environment'],
        }),
        backups: help({
          summary:
            'Die Backups, die diese Datenbank in den Bucket der ausgewählten Umgebung geschrieben hat.',
          body: [
            'Das erste Backup entsteht am Ende eines Deployments, spätere nach Zeitplan. Ein Backup gehört zu der Umgebung, in der es entstand, deshalb ändert sich die Liste mit der ausgewählten Umgebung.',
          ],
          terms: ['environment', 'server'],
        }),
        exports: help({
          summary:
            'Nehmen Sie die Daten, die dieser Service in einer Umgebung hat, als ZIP-Archiv mit.',
          body: [
            'Wählen Sie die Umgebung im Menü der Export-Schaltfläche aus. Ein Export wird im Hintergrund vorbereitet und kann eine Weile dauern. Das Archiv wird einige Tage aufbewahrt und dann gelöscht, laden Sie es also bald nach der Fertigstellung herunter.',
          ],
          terms: ['environment', 'deployment'],
        }),
        activityLog: help({
          summary:
            'Was sich an diesem Service und an jedem seiner Deployments geändert hat, neueste zuerst.',
          body: [
            'Jede gespeicherte Version, jedes Deployment und jeder Abgleichlauf schreibt hierher. Wählen Sie eine Umgebung aus, um nur die Einträge eines Deployments zu lesen.',
          ],
          terms: ['service', 'deployment', 'provisionerStatus'],
        }),
      },
      artifact: {
        sha256: 'SHA-256',
        errorText:
          'Die hochgeladenen Dateien konnten nicht geladen werden, daher fehlen Datei und Prüfsumme.',
      },
      link: {
        unknownService: 'unbekannter Service',
        errorText:
          'Die verlinkten Services konnten nicht geladen werden, daher fehlen ihre Namen und Variablen.',
      },
    },
  },
  dynamicForm: {
    addItem: '{title} hinzufügen',
    noEntries: 'Noch keine Einträge.',
    noCustomControl: 'Für „{type}“ ist kein Bedienelement registriert.',
    invalidItem: 'Unvollständig - entfernen Sie den Eintrag oder fügen Sie ihn erneut hinzu.',
    atMaxItems: 'Es können nicht mehr als {count} hinzugefügt werden.',
    belowMinItems: 'Mindestens {count} müssen in der Liste sein, bevor gespeichert werden kann.',
    removeEntry: 'Eintrag entfernen',
    needsService: 'Verfügbar, sobald der Service erstellt ist.',
    artifact: {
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
      noSource: 'Für „{entity}“ ist keine Datenquelle registriert.',
      loadFailed: '{label} konnten nicht geladen werden.',
    },
    environmentEntityList: {
      pickEntity: 'Eintrag auswählen…',
      pickEnvironment: 'Umgebung auswählen…',
      loadFailed: 'Die Einträge konnten nicht geladen werden.',
    },
    serviceLink: {
      empty: 'Noch keine Links.',
      add: 'Link hinzufügen',
      remove: 'Link entfernen',
      pickService: 'Service auswählen…',
      groups: 'Variablen',
      groupsHint: 'Wählen Sie die Variablengruppen aus, die die Anwendung erhält.',
      noGroups: 'Dieser Service bietet keine Variablen an.',
      loadFailed: 'Die Services konnten nicht geladen werden.',
      groupsFailed: 'Die Variablen dieses Services konnten nicht geladen werden.',
      secret: 'geheim',
      confirm: 'Verlinken',
    },
  },
};
