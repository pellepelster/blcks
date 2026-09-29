import type { ConfigurationTexts } from './configuration-texts';
import { help, type Glossary } from './help-text';
import { plural } from './message-format';

/**
 * The English catalog, and the source of truth for the message shape. Every other locale is
 * declared `: Messages`, so a missing or misspelled key there is a compile error.
 *
 * Keys are `<feature>.<component>.<role>`: the feature folder under `src/app`, plus one
 * cross-cutting `common` for the shared shells and vocabulary; the component; and the role the
 * string plays (`title`, `errorText`, `count`), never the English wording, so re-phrasing copy
 * renames no key. Reuse a key within a feature, never across features. Generic vocabulary belongs
 * under `common`.
 *
 * Messages hold words only. A decorative glyph (`+`, `×`, `←`, `→`) stays in the template.
 *
 * A counted message is wrapped in `plural()` and read with `Translations.plural()`, which picks the
 * CLDR category for the locale; never write `{count} things` as a bare string. A message with a
 * placeholder goes through `Translations.format()`, and the whole sentence stays in one message, so
 * a locale can put the placeholder where its grammar needs it.
 *
 * Do not add `as const`: it infers literal types and makes every string unassignable to `Messages`.
 */
export const en = {
  common: {
    loading: 'Loading...',
    cancel: 'Cancel',
    close: 'Close',
    yes: 'Yes',
    no: 'No',
    add: 'Add',
    remove: 'Remove',
    save: 'Save',
    saving: 'Saving...',
    creating: 'Creating...',
    select: 'Select...',
    back: 'Back',
    continue: 'Continue',
    refresh: 'Refresh',
    checking: 'Checking...',
    /** A delete dialog: the action that opens it, its submit, and the submit while it runs. */
    deleteAction: 'Delete...',
    delete: 'Delete',
    deleting: 'Deleting...',
    removing: 'Removing...',
    list: {
      errorText: 'Could not load data.',
      emptyText: 'Nothing here yet.',
    },
    column: {
      name: 'Name',
      status: 'Status',
      /**
       * What the provisioner is doing to the thing, which `statusValue` names: `idle` is a resource
       * nothing is being done to. Every reading of an entity's own status is labelled with this;
       * plain `status` is for the others, such as a takeout's.
       */
      provisionerStatus: 'Provisioner status',
      health: 'Health',
      type: 'Type',
      /** The type of the service a deployment rolls out; see the CLI's `service type`. */
      serviceType: 'Service type',
      value: 'Value',
      created: 'Created',
      updated: 'Updated',
      version: 'Version',
      environment: 'Environment',
      environments: 'Environments',
      service: 'Service',
      server: 'Server',
      serverType: 'Server type',
      time: 'Time',
      servedAt: 'Served at',
    },
    /**
     * The tab labels of the service, deployment, server and domain views. Which tabs a view carries
     * is stated in its tab list, such as service-tabs.ts and deployment-tabs.ts.
     */
    tab: {
      configuration: 'Configuration',
      publish: 'Publish',
      endpoints: 'Endpoints',
      connect: 'Connect',
      logs: 'Logs',
      metrics: 'Metrics',
      backups: 'Backups',
      exports: 'Takeouts',
      activityLog: 'Activity log',
    },
    /** The endpoints tab of every service type. */
    endpoints: {
      errorText: 'Could not load the endpoints.',
    },
    /** Heading of the per-environment rollup on a service's overview panel. */
    deployedIn: 'Deployed in',
    notDeployed: 'Not deployed anywhere yet.',
    /** A tab of a service or deployment whose service runs in no environment yet. */
    notDeployedAnywhere: 'Not deployed anywhere yet. Deploy it into an environment first.',
    pagination: {
      label: 'Pagination',
      previous: 'Previous',
      next: 'Next',
    },
    validation: {
      required: 'This field is required.',
      invalid: 'Invalid value.',
      tooShort: 'Must be at least {min} characters.',
      tooLong: 'Must be at most {max} characters.',
      tooSmall: 'Must be at least {min}.',
      tooLarge: 'Must be at most {max}.',
      /** The maintenance window rules, see timeWindowValidator and recurrenceValidator. */
      windowIncomplete: 'Enter a start and an end time.',
      windowEmpty: 'The end must differ from the start.',
      windowStep: 'Start and end must be multiples of {step} minutes.',
      windowTooShort: 'The window must be at least {min} long.',
      windowTooLong: 'The window must be at most {max} long.',
      weekdaysRequired: 'Select at least one day.',
      monthDayRequired: 'Select the week and the day.',
    },
    /** The time window control (blcks-time-window-select). All times are UTC. */
    timeWindow: {
      start: 'Start (UTC)',
      end: 'End (UTC)',
      /** {duration} is written as `4 h 30 min`. */
      summary: '{start} – {end} UTC · {duration}',
      nextDay: 'ends the next day',
      local: 'In your time zone: {start} – {end}',
      limits: 'Between {min} and {max}, in steps of {step} minutes.',
    },
    /** The recurrence control (blcks-recurrence-select). */
    recurrence: {
      kind: {
        daily: 'Daily',
        weekly: 'Weekly',
        monthly: 'Monthly',
      },
      days: 'Days',
      week: 'Week of the month',
      day: 'Day',
      weeks: {
        FIRST: 'First',
        SECOND: 'Second',
        THIRD: 'Third',
        FOURTH: 'Fourth',
        LAST: 'Last',
      },
    },
    /** The copy action beside a value; {label} names the value ("the password"). */
    copyButton: {
      copy: 'Copy',
      copied: 'Copied',
      /** Where the clipboard api is unavailable, the button selects the text instead. */
      select: 'Select',
      copyLabel: 'Copy {label}',
      selectLabel: 'Select {label}',
    },
    /** The reveal action beside a secret; {label} names the secret ("the password"). */
    secret: {
      show: 'Show',
      hide: 'Hide',
      showLabel: 'Show {label}',
      hideLabel: 'Hide {label}',
    },
    // Server-sent status and health values, rendered through the status/health label
    // pipes. English is deliberately identity - the wire values already read as
    // English words. An unmapped value falls through to the raw string.
    statusValue: {
      ok: 'ok',
      idle: 'idle',
      working: 'working',
      pending: 'pending',
      // Only a deployment reads `waiting`, and the entity it waits for is always its server, so
      // the label can name it. An entity that waits for something else needs its own value.
      waiting: 'waiting for server',
      error: 'error',
      unknown: 'unknown',
      // A domain that is not verified yet, by what its verification record says. The same two
      // words as `healthValue`, which says the same thing about one dns record of the verify tab.
      missing: 'missing',
      mismatch: 'mismatch',
      // takeout statuses
      created: 'queued',
      running: 'running',
      finished: 'finished',
      failed: 'failed',
      expired: 'expired',
    },
    /**
     * What a service type is called where a reader sees it, keyed by the type, which stays the
     * canonical term in urls, routes and configuration. The navigation uses the same words.
     */
    /** A count of virtual cpus, as a server type offers them. */
    vcpus: plural({ one: '{count} vCPU', other: '{count} vCPUs' }),
    /** The heading of a service view and of its older versions; see `serviceTitle`. */
    serviceTitle: '{type} service {name}',
    /** The heading of a type's own list; see `serviceListTitle`. */
    serviceListTitle: '{type} services',
    serviceType: {
      'java-spring': 'Java Spring',
      'postgresql-standalone': 'PostgreSQL',
      'php-fpm': 'PHP',
      'keycloak-standalone': 'Keycloak',
      pages: 'Pages',
    },
    /** The name a reader knows a provider by; the keys are the backend's `PROVIDER_TYPE`. */
    providerType: {
      'hetzner-cloud': 'Hetzner Cloud',
      aws: 'AWS',
      libvirt: 'libvirt',
    },
    healthValue: {
      healthy: 'healthy',
      /** The type takes no readings at all; the backend sends this, see `reportedHealth`. */
      not_checked: 'not checked',
      unhealthy: 'unhealthy',
      unknown: 'unknown',
      // per-DNS-record health on the domain verify tab; lowercase like every other value here,
      // and unlike the keys, which are what the backend sends
      OK: 'ok',
      MISSING: 'missing',
      MISMATCH: 'mismatch',
    },
    /** The help drawer and the toggles that open it; see `help/help-context.ts`. */
    help: {
      title: 'Help',
      /** The word of the link that opens the drawer from an empty state. */
      open: 'Help',
      openLabel: 'Open the help',
      closeLabel: 'Close the help',
      /** Above the active tab's section in the drawer; {label} is the tab's name. */
      tabHeading: 'Tab: {label}',
      terms: 'Terms',
      none: 'This page has no help yet.',
      /** The toggle beside a field's label; {label} is the field's name. */
      fieldOpenLabel: 'Explain {label}',
      fieldCloseLabel: 'Hide the explanation of {label}',
      /** The keyboard shortcut, named in the drawer's footer. */
      shortcut: 'Press ? on any page to open or close the help.',
    },
    /** The console's copy of the glossary; a help entry names the terms it uses. */
    glossary: {
      environment: {
        title: 'Environment',
        text: 'A stage where your services run. An environment holds its own servers, secrets, backups and logs.',
      },
      service: {
        title: 'Service',
        text: 'What you run: an application, a static website, a PostgreSQL instance or anything else. A service has a type and a versioned configuration.',
      },
      serviceType: {
        title: 'Service type',
        text: 'The kind of a service: Pages for static websites, Java Spring for Spring Boot applications, PostgreSQL for database services. The type decides which features a service has.',
      },
      link: {
        title: 'Link',
        text: 'A connection from one service to another service of your account. The service that links inherits environment variables from the target.',
      },
      deployment: {
        title: 'Deployment',
        text: 'One rollout of one version of a service into one environment. A newer deployment replaces the older one.',
      },
      activeDeployment: {
        title: 'Active deployment',
        text: 'The latest deployment of a service.',
      },
      serviceEnvironment: {
        title: 'Service environment',
        text: 'A service as it exists in one environment. It keeps what stays the same across deployments: which servers the service runs on, and its secrets there.',
      },
      server: {
        title: 'Server',
        text: 'A virtual or physical server at a provider. The first deployment of a service into an environment creates its server, and deleting the deployment removes it again.',
      },
      serverType: {
        title: 'Server type',
        text: 'The size of a server: CPUs, memory and disk. You select it when a deployment brings a new server.',
      },
      domain: {
        title: 'Domain',
        text: 'One of your own addresses. A domain points at one service in one environment.',
      },
      sbom: {
        title: 'SBOM',
        text: 'The list of the software a server has installed. The server scans itself after it installs updates.',
      },
      provisionerStatus: {
        title: 'Provisioner status',
        text: 'What Solidblocks is doing right now: idle when there is nothing to do, pending or working while it changes something, error when a change failed.',
      },
      health: {
        title: 'Health',
        text: 'Whether a server, a deployment or anything else responds.',
      },
    } satisfies Glossary,
  },
  sideBar: {
    section: 'Manage',
    home: 'Home',
    services: 'Services',
    domains: 'Domains',
    deployments: 'Deployments',
    servers: 'Servers',
    environments: 'Environments',
    activityLog: 'Activity log',
    cli: 'CLI',
    tutorial: 'Tutorial',
    logout: 'Log out',
    /** The toggle in the top bar, which only a narrow screen shows. */
    openLabel: 'Open the navigation',
    closeLabel: 'Close the navigation',
  },
  landing: {
    register: 'Register',
    registerTitle: 'Create your account',
    registerText:
      'Managed services without the busywork, with a human when you need one. Publish static websites with a single hugo deploy, spin up managed PostgreSQL databases, or bring your own services – on your own domains with automatic HTTPS. Backups, monitoring and updates are always included, and your data stays yours: take all of it out and leave whenever you want. Create a free account and have your first service online in minutes.',
    login: 'Log in',
    loginTitle: 'Welcome back',
    loginText: 'Log in if you already have an account.',
    /** The product name beside the logo; a name, so both catalogs write it alike. */
    brand: 'Solidblocks',
    /** The link to the imprint below the cards. */
    imprint: 'Imprint',
  },
  home: {
    // Fallback only - the page is titled with `tenantTitle` once whoami answers.
    title: 'Account',
    /** The heading once the tenant is known; `name` is the tenant name. */
    tenantTitle: 'Account {name}',
    // Names the three things the page lists, in the order a reader meets them. The
    // environment limit stays out of it: the backend owns it
    // (`solidblocks.limits.environments-per-tenant`), and a number repeated here would drift
    // from the enforced one.
    subtitle:
      'Start with a service you want to run. Create an environment, which is where it runs. A deployment then puts one version of that service into the environment and keeps it running.',
  },
  register: {
    title: 'Register',
    success: 'Registered {name} ({email}). Follow the link in the email to set your password.',
    // The account is there; only the email is not. Says what to do about it rather than
    // reading as a failure, because registering again would only find the name taken.
    mailPending:
      'Registered {name} ({email}), but the email with the link to finish your registration could not be sent. Ask for it again below.',
    noMail: 'No email? Ask for it again:',
    resend: 'Send the email again',
    resending: 'Sending...',
    // Says nothing about whether the address is known here, which is what the endpoint answers.
    resent: 'The email to finish your registration is on its way.',
    resendFailed: 'The email could not be requested.',
    name: 'Name',
    // The address itself is rendered next to this in the template, so that the code
    // styling and the `<name>`/`<root_domain>` placeholders stay out of the catalogs.
    nameHint:
      'The name determines the address of all services that do not use one of your own domains:',
    email: 'Email',
    submit: 'Register',
    submitting: 'Registering...',
    back: 'Go to the start page',
    failed: 'Registration failed.',
  },
  activityLog: {
    list: {
      title: 'Activity log',
      subtitle:
        'Everything that happened in this account. Use it to check what a deployment did or when something went wrong.',
      errorText: 'Could not load the activity log.',
      emptyText: 'No activity yet.',
      column: {
        severity: 'Severity',
        scope: 'Scope',
        message: 'Message',
      },
    },
    /** The three severities the backend records, see `ActivityLogSeverity`. */
    severity: {
      info: 'info',
      warning: 'warning',
      error: 'error',
    },
    /** Head of the tab a service hosts; a rollout's entries are the service's too. */
    service: {
      subtitle: 'What changed on this service and on each of its deployments.',
      /** The picker's first choice: the whole service, which is where a reader starts. */
      allEnvironments: 'all',
    },
    deployment: {
      subtitle: 'What changed on this deployment.',
    },
    server: {
      subtitle: 'What changed on this server.',
    },
  },
  welcome: {
    dialog: {
      title: 'Welcome to Solidblocks',
      doNotShowAgain: 'Do not show again',
    },
  },
  notFound: {
    title: 'Page not found',
    text: 'There is no page at this address. It may have moved, or the link is wrong.',
    home: 'Go to the start page',
  },
  tutorial: {
    title: 'Tutorial',
    errorText: 'Could not load the tutorial.',
  },
  /** The imprint page; its text is a markdown file, see `imprint/imprint.ts`. */
  imprint: {
    title: 'Imprint',
    errorText: 'Could not load the imprint.',
    back: 'Back to the start page',
  },
  cli: {
    title: 'CLI',
    subtitle: 'The command line tool for Solidblocks.',
    /** What the tool is for, before the reader decides to download it. */
    intro:
      'blcks-cli lets you work with Solidblocks on the command line. Download the binary for your local machine, install it, and log in with it.',
    archLabel: 'Architecture',
    /** Names the tab bar that selects the operating system the instructions are for. */
    platformLabel: 'Operating system',
    /** Above the download links; the commands below them are for the selected architecture. */
    downloadHint: 'Download the binary for your local machine:',
    /** The link's aria-label; {file} is the file name ("blcks-cli-linux-amd64"). */
    downloadLabel: 'Download {file}',
    installHint: 'Then install it:',
    /** Names the copied thing for the copy button ("Copy the install commands"). */
    copyInstall: 'the install commands',
    windowsPathHint: 'Add that directory to your PATH, then open a new terminal.',
    /** The operating systems the CLI is built for, as a reader knows them. */
    platforms: {
      linux: 'Linux',
      macos: 'macOS',
      windows: 'Windows',
    },
  },
  environments: {
    listOverview: {
      subtitle: 'the places your services are deployed into',
      count: plural({ one: '{count} environment', other: '{count} environments' }),
    },
    list: {
      title: 'Environments',
      subtitle:
        'An environment is where your services are deployed. Multiple environments can be used to support your software development lifecycle. Each environment keeps its own servers, backups, secrets and logs.',
      action: 'Create environment',
      errorText: 'Could not load environments.',
      emptyText: 'No environments yet.',
      column: {
        resourceId: 'Resource ID',
      },
    },
    add: {
      title: 'Create environment',
      label: 'Environment name',
      description:
        'Lowercase letters, digits and hyphens, starting with a letter. It cannot be changed later.',
      submit: 'Create environment',
      submitting: 'Creating...',
      invalidFormat:
        'Must start with a letter and contain only lowercase letters, digits and hyphens.',
      failed: 'Could not create the environment.',
      help: help({
        summary:
          'The name identifies the environment in the console, in blcks-cli and in the names of its servers.',
        body: [
          'Use a short word that says what the environment is for, such as staging or production.',
        ],
        terms: ['environment'],
      }),
    },
    view: {
      /** The heading of the view: the kind and the name, see FRONTEND.md. */
      title: 'Environment {name}',
      subtitle:
        'An environment, with its own servers, backups, secrets and logs. Below you see what is deployed into it and the servers it runs on.',
      errorText: 'Could not load the environment.',
      help: help({
        summary:
          'An environment is a place where your services run, with servers, secrets, backups and logs of its own.',
        body: [
          'Your account starts with a default environment. Create more to keep things apart, for example a staging and a production environment. The name is all you set; the keys, the certificate authorities and the backup bucket come with it.',
          'A service reaches an environment through a deployment. The first deployment of a service into an environment brings a server, and deleting the deployment removes it again.',
        ],
        terms: ['environment', 'deployment', 'server'],
      }),
      tab: {
        activeDeployments: 'Active deployments',
        maintenanceWindow: 'Maintenance window',
      },
      tabHelp: {
        activeDeployments: help({
          summary: 'The servers of this environment and the services that run on each of them.',
          body: [
            'A server that carries no service stays in the list, because it is still part of the environment. A service that runs on no server of its own, such as a static website, is listed below the servers.',
          ],
          terms: ['activeDeployment', 'server'],
        }),
        maintenanceWindow: help({
          summary:
            'When Solidblocks may disrupt the servers of this environment, for example to restart them into a new kernel.',
          body: [
            'An environment has one maintenance window or none. It repeats every day, on some days of the week, or on one day of the month, and its times are UTC. A window whose end is before its start ends on the next day.',
            'Without a window, Solidblocks does not restart the servers of the environment on its own.',
          ],
          terms: ['environment', 'server'],
        }),
      },
      activeDeployments: {
        description:
          'The servers of this environment and the services that run on each of them. A server ' +
          'that carries no service stays in the list, because it is still part of the environment.',
        errorText: 'Could not load what runs in the environment.',
        emptyText:
          'Nothing runs in this environment yet. The first deployment of a service into it brings a server.',
        /** The row of a machine that no service is deployed on. */
        noDeployments: 'Nothing deployed',
        /** Heading of the group of services that run on no machine of the environment. */
        withoutServer: 'Without a server',
        withoutServerHint:
          'These services are served through Solidblocks and run on no server of their own.',
      },
      /** The maintenance window tab; see EnvironmentMaintenanceWindowTab. */
      maintenanceWindow: {
        description:
          'When pending maintenance actions are executed, for example to reboot into a new kernel. All times are UTC.',
        errorText: 'Could not load the maintenance window.',
        none: 'This environment has no maintenance window. Solidblocks does not restart its servers on its own.',
        set: 'Set window',
        edit: 'Edit',
        failed: 'Could not save the maintenance window.',
        removeFailed: 'Could not remove the maintenance window.',
        recurrenceLabel: 'Repeats',
        timeLabel: 'Time',
        endsNextDay: 'The window ends on the day after it starts.',
        next: 'Next window',
        yourTime: 'your time',
        /** The window as one sentence; {time} is the `time` entry filled in. */
        schedule: {
          time: '{start} – {end} UTC',
          daily: 'Every day, {time}',
          weekly: 'Every {days}, {time}',
          monthly: 'On the {week} {day} of every month, {time}',
          /** The ordinal inside the monthly sentence. */
          weeks: {
            FIRST: 'first',
            SECOND: 'second',
            THIRD: 'third',
            FOURTH: 'fourth',
            LAST: 'last',
          },
        },
      },
    },
  },
  deployments: {
    delete: {
      title: 'Delete {service} from {environment}',
      intro:
        'This removes the service from the environment and destroys the server it runs on. The removal runs in the background and shows as deleting until it is done.',
      failed: 'Could not delete the deployment.',
      /** The action bar's word for a deployment whose removal was asked for and runs. */
      deleting: 'deleting',
      deleted: 'deleted',
    },
    view: {
      /** The heading of the view: the kind, the service and the environment. */
      title: 'Deployment of {service} in {environment}',
      subtitle:
        'One version of a service, running in one environment. This page shows how it is doing and which server it runs on.',
      /** Names the action bar of the view, which holds buttons alone. */
      actions: 'Deployment actions',
      errorText: 'Could not load the deployment.',
      help: help({
        summary: 'A deployment is one version of a service, rolled out into one environment.',
        body: [
          'The overview says which version runs, what Solidblocks is doing to it and whether it answers. A newer deployment of the same service into the same environment replaces this one.',
          'Delete removes the service from the environment: the deployment is taken off its server, and the server goes with it. The service itself and its configuration stay, and you can deploy it again.',
        ],
        terms: [
          'deployment',
          'activeDeployment',
          'serviceEnvironment',
          'provisionerStatus',
          'health',
        ],
      }),
      /** Help for every tab a deployment can carry; the labels are `common.tab`. */
      tabHelp: {
        publish: help({
          summary: 'How to publish content into the bucket of this environment.',
          body: [
            'Add the deployment target shown here to your site configuration and publish with hugo deploy, using the credentials of this environment. Any S3 client works the same way.',
          ],
          terms: ['deployment', 'domain'],
        }),
        logs: help({
          summary: 'The log lines the server of this deployment wrote, newest last.',
          body: ['The tab reads the last seven days and follows new lines while it is open.'],
          terms: ['deployment', 'server'],
        }),
        metrics: help({
          summary: 'Metrics of this deployment, over a window of time.',
          body: [
            'A service on a server of its own shows the metrics of that server: CPU, memory, disk and, for a Java service, the JVM. A website shows the traffic of the environment instead. Select the window at the top.',
            'A dashed line across the charts marks a deployment made in the window. The row above the charts names each one and links to it.',
          ],
          terms: ['deployment', 'server'],
        }),
        endpoints: help({
          summary: 'How this deployment can be reached.',
          body: [
            'A PostgreSQL instance is reached at a host and a port, with an account. An application and a website are reached at the addresses they are served on.',
          ],
          terms: ['deployment', 'domain'],
        }),
        connect: help({
          summary: 'Reach the server of this deployment from your local machine with blcks-cli.',
          body: ['The command opens a tunnel to a port the service exports.'],
          terms: ['deployment', 'server'],
        }),
        backups: help({
          summary: 'The backups of the PostgreSQL instance of this deployment.',
          body: [
            'The first backup is taken at the end of the deployment, later ones on a schedule.',
          ],
          terms: ['deployment', 'environment'],
        }),
        exports: help({
          summary: 'Take the data this deployment holds with you, as a zip archive.',
          body: [
            'A takeout is prepared in the background and can take a while. The archive is kept for a few days and then deleted, so download it soon after it is finished.',
          ],
          terms: ['deployment'],
        }),
        activityLog: help({
          summary: 'What Solidblocks did to this deployment.',
          body: [
            'Every reconcile run writes here: what it changed, what it could not change and why.',
          ],
          terms: ['deployment', 'provisionerStatus'],
        }),
      },
      logs: {
        errorText: 'Could not load the logs.',
        emptyText: 'No log lines in the last seven days.',
        searchPlaceholder: 'Search messages',
        live: 'Live',
        deploymentOnly: 'This deployment only',
        column: {
          level: 'Level',
          message: 'Message',
        },
      },
    },
    listOverview: {
      subtitle: 'your services as they run right now, one version per environment',
      count: plural({ one: '{count} deployment', other: '{count} deployments' }),
    },
    list: {
      title: 'Deployments',
      subtitle:
        'This is what runs right now. A deployment is one rollout of a service into an environment. It holds the configuration version you rolled out and creates the server that runs it. Deploy a newer version of the same service to replace it.',
      errorText: 'Could not load deployments.',
      emptyText: 'No deployments yet. Create your first one.',
      action: 'Create deployment',
    },
    wizard: {
      title: 'Create deployment',
      subtitle: 'Select a service and an environment, and Solidblocks rolls it out for you.',
      errorText: 'Could not load the deployment options.',
      selectService: 'Select a service',
      noServices: 'No services available. Create a service first.',
      selectVersion: 'Select a version',
      loadingVersions: 'Loading versions...',
      versionsErrorText: 'Could not load the versions of this service.',
      noVersions:
        'This service has no stored configuration versions – its current configuration will be deployed.',
      selectEnvironment: 'Select an environment',
      noEnvironments: 'No environments available.',
      defaultEnvironment: 'default',
      selectServerType: 'Select a server type for the new server',
      /** The first option of the picker, while no server type is chosen. */
      chooseServerType: 'Select a server type',
      noServerTypes: 'No server types available.',
      currentServer:
        'This service is already deployed in this environment and stays on its server:',
      noServerAssigned: 'This deployment runs without a server.',
      submit: 'Create deployment',
      failed: 'Could not create the deployment.',
      /** What a step still needs, shown when Continue or Create is selected before it is done. */
      required: {
        service: 'Select a service to continue.',
        version: 'Select a version to continue.',
        environment: 'Select an environment to continue.',
        serverType: 'Select a server type to continue.',
      },
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle:
        'Here you connect your own domains. Create a domain and point it at a service in an environment.',
      errorText: 'Could not load domains.',
      emptyText: 'No domains yet. Create your first one.',
      action: 'Create domain',
    },
    listOverview: {
      subtitle: 'your own addresses for your services',
      count: plural({ one: '{count} domain', other: '{count} domains' }),
    },
    view: {
      title: 'Domain {name}',
      actions: 'Domain actions',
      subtitle:
        'This domain points at one service in one environment. Here you see what it serves and whether the address is set up correctly.',
      errorText: 'Could not load the domain.',
      help: help({
        summary: 'A domain is one of your own addresses, served by one service in one environment.',
        body: [
          'Create the domain here, then create the DNS records named on the Verify tab at your DNS provider. Solidblocks checks the records regularly, and the health of the domain shows whether they are correct.',
        ],
        terms: ['domain', 'service', 'environment', 'health'],
      }),
      tab: {
        verify: 'Verify',
      },
      tabHelp: {
        configuration: help({
          summary: 'The settings of the domain.',
          body: [
            'The name cannot be changed: a domain with a different name is a different domain, with records of its own. A domain carries no further settings yet.',
          ],
          terms: ['domain'],
        }),
        verify: help({
          summary: 'The DNS records the domain needs, and whether your DNS provider has them.',
          body: [
            'Create each record exactly as shown. A record is ok when it matches, missing when there is none, and mismatch when it points elsewhere.',
            'The TXT record proves that the domain is yours. Create it, then verify the domain. A domain is pending until then and cannot be connected to a page.',
          ],
          terms: ['domain', 'health'],
        }),
      },
    },
    add: {
      title: 'Create domain',
      label: 'Domain name',
      description: 'A fully qualified domain name, e.g. example.com. It cannot be changed later.',
      submit: 'Create domain',
      submitting: 'Creating...',
      invalidFormat: "Must be a domain name like 'example.com'.",
      failed: 'Could not create the domain.',
      help: help({
        summary: 'The full name of the domain you own, as you would type it into a browser.',
        body: [
          'Write the name without a protocol and without a path: example.com or www.example.com. A subdomain is its own domain here.',
          'Solidblocks does not register domains. The domain has to exist at your DNS provider before its records can be verified.',
        ],
        terms: ['domain'],
      }),
    },
    delete: {
      title: 'Delete {domain}',
      intro:
        'This removes the domain from your account. Services are not changed, but nothing is served on this address anymore.',
      failed: 'Could not delete the domain.',
    },
    configuration: {
      immutable: 'The domain name cannot be changed later.',
    },
    verification: {
      column: 'Verified',
      verified: 'Verified',
      pending: 'Pending',
    },
    verify: {
      errorText: 'Could not load the verification state.',
      title: 'Verification',
      hint: 'Create these DNS records for the domain. The TXT record proves that the domain is yours. Solidblocks checks the address records again regularly.',
      record: 'Record',
      found: 'Found',
      copyLabel: 'the {type} record value',
      action: 'Verify now',
      verifying: 'Verifying...',
      verifiedAt: 'Verified on',
      pendingHint: 'Create the TXT record, then verify the domain.',
      failed: 'Could not verify the domain.',
    },
  },
  javaSpring: {
    list: {
      subtitle:
        'Create Java Spring services and deploy them into an environment. Solidblocks brings the server and keeps the application running.',
      errorText: 'Could not load Java Spring services.',
      emptyText: 'No Java Spring services yet. Create your first one.',
      action: 'Create service',
    },
    view: {
      errorText: 'Could not load the Java Spring service.',
    },
    endpoints: {
      /** No public port, or a machine that has not reported its address yet. */
      noAddressText: 'No address yet. Make one port public on the configuration tab.',
    },
    version: {
      /** The browser tab of an older version: the view title and the version, which tells two tabs apart. */
      pageTitle: '{title}, version {version}',
      subtitle: 'An older version of the service, with its configuration as it was saved.',
      actions: 'Version navigation',
      older: 'Older version',
      newer: 'Newer version',
      current: 'Current version',
      notFound: 'This version does not exist.',
      errorText: 'Could not load the version history.',
    },
  },
  postgresql: {
    list: {
      subtitle:
        'Your PostgreSQL services. Create one, then deploy it into an environment. Solidblocks takes care of the server, the backups and the updates.',
      errorText: 'Could not load the PostgreSQL services.',
      emptyText: 'No PostgreSQL services yet. Create your first one.',
      action: 'Create service',
    },
    view: {
      errorText: 'Could not load the PostgreSQL service.',
    },
    backups: {
      errorText: 'Could not load the backups.',
      /** No repository at all, which is not an empty repository. */
      notDeployed: 'This service is not deployed here, so there are no backups yet.',
      emptyText: 'No backups yet. The first one is taken shortly after the instance is deployed.',
      /** The rollout is still running, so there is nothing on the machine to ask yet. */
      deploying:
        'This instance is still being deployed. Its first backup is taken at the end of the rollout.',
      /** Generic on purpose: what pgbackrest said is in the controller log, not on this screen. */
      repositoryProblem: 'The backup repository of this instance cannot be read. Contact support.',
      running: 'a backup is running',
      failed: 'failed',
      /**
       * What the instance is asked to keep, which is not what it already holds: a repository
       * reaches its window one weekly backup at a time, so a young instance lists less than this.
       * Saying so here is what keeps a young repository from reading as a broken one.
       */
      recoveryWindow: plural({
        one: 'Backups are kept for {count} day.',
        other: 'Backups are kept for {count} days.',
      }),
      type: { full: 'full', diff: 'differential', incr: 'incremental' },
      column: {
        label: 'Backup',
        started: 'Started',
        finished: 'Finished',
        size: 'Database size',
        repository: 'Stored size',
      },
    },
    endpoints: {
      host: 'Host',
      port: 'Port',
      database: 'Database',
      user: 'Database user',
      password: 'Password',
      jdbc: 'JDBC URL',
      copyPassword: 'the password',
      copyJdbc: 'the JDBC URL',
      way: { general: 'General' },
      // a name is quoted the way the backend quotes one: 'orders', never "orders"
      describeGeneral: "Connect to database '{database}' as the superuser.",
      describeDatabase: "Connect to database '{database}' as the admin user.",
      /** Deployed here, but the machine has not reported its address yet. */
      noHost: 'The server in this environment has not reported an address yet.',
    },
  },
  pages: {
    list: {
      subtitle:
        'Create a page to publish a static website and Solidblocks serves it with HTTPS. Connect one of your domains to serve it on your own address.',
      errorText: 'Could not load pages.',
      emptyText: 'No pages yet. Create your first one.',
      action: 'Create page',
    },
    view: {
      errorText: 'Could not load the page.',
    },
    endpoints: {
      /** An environment the page is reachable in, but has not been rolled out to yet. */
      notDeployedText:
        'Nothing is deployed here yet, so the address answers with a maintenance page.',
      /** An environment no name routes to: not the tenant's default, and no domain connected. */
      noAddressText:
        'No address yet. Connect a domain to this environment on the configuration tab.',
      emptyText: 'This Pages service has no environments.',
    },
    metrics: {
      errorText: 'Could not load the metrics.',
      emptyText: 'No requests in the selected period.',
      chartLabel: 'Requests grouped by HTTP status class',
      kpi: {
        totalRequests: 'Total requests',
        errorRate: 'Error rate',
        errorHint: '4xx + 5xx',
        totalBytes: 'Bytes served',
      },
      statusClass: {
        success: '2xx Success',
        redirect: '3xx Redirect',
        clientError: '4xx Client error',
        serverError: '5xx Server error',
      },
      requests: {
        title: 'Requests',
      },
      sizes: {
        title: 'Response sizes',
        label: 'Bytes served',
        chartLabel: 'Bytes served per time bucket',
      },
      agents: {
        title: 'Clients',
        chartLabel: 'Requests grouped by client over the selected period',
        emptyText: 'No client information for the selected period.',
        historyTitle: 'Clients over time',
        historyChartLabel: 'Requests per client family and time bucket',
        // the chart stacks these families; the list below names the groups inside them
        family: {
          browser: 'Browsers',
          ai: 'AI crawlers',
          search: 'Search engines',
          seo: 'SEO crawlers',
          feed: 'Feed readers',
          script: 'Scripts and SDKs',
          scanner: 'Scanners and probes',
          other: 'Unrecognized',
        },
        // proper nouns stay as they are in both catalogs; only the descriptive
        // buckets are worth translating
        group: {
          anthropic: 'Anthropic',
          openai: 'OpenAI',
          google: 'Google',
          bing: 'Bing',
          meta: 'Meta',
          amazon: 'Amazon',
          perplexity: 'Perplexity',
          'ai-crawler': 'Other AI crawler',
          'search-engine': 'Search engine',
          'seo-crawler': 'SEO crawler',
          'feed-reader': 'Feed reader',
          'security-scanner': 'Security scanner',
          exploit: 'Exploit attempt',
          sdk: 'Script or SDK',
          chrome: 'Chrome',
          firefox: 'Firefox',
          safari: 'Safari',
          edge: 'Edge',
          'other-browser': 'Other browser',
          other: 'Unrecognized',
        },
      },
    },
    publish: {
      targetHint:
        'Publish this page with hugo deploy by adding this deployment target to your site configuration:',
      commandHint: "Then publish with the page's publish credentials:",
      copyTarget: 'the deployment target',
      copyCommand: 'the deploy command',
      /** Names the secret key for the show and hide actions of the deploy command. */
      secretKey: 'the secret key',
      credentialsErrorText: 'Could not load the publish credentials.',
      /** The credentials come with the first deployment into the environment, so there are none before. */
      notDeployed:
        'Deploy the page into this environment first. The publish credentials are created with the first deployment.',
    },
  },
  servers: {
    listOverview: {
      subtitle: 'the servers that were created for your deployments',
      count: plural({ one: '{count} server', other: '{count} servers' }),
    },
    list: {
      title: 'Servers',
      subtitle:
        'These are the servers your deployments run on. The first deployment into an environment brings its server along. Open a server to see what runs on it and how it is doing.',
      errorText: 'Could not load servers.',
      emptyText: 'No servers yet. The first deployment of a service creates one.',
      column: {
        providerType: 'Provider type',
        vcpus: 'vCPUs',
        memory: 'Memory',
        disk: 'Disk',
        deployment: 'Deployment',
      },
    },
    view: {
      title: 'Server {name}',
      subtitle: 'The server one deployment runs on.',
      errorText: 'Could not load the server.',
      help: help({
        summary: 'A server runs at a provider and is created for one deployment.',
        body: [
          'The overview names the provider, the server type and the size of the server. Solidblocks creates a server with the first deployment of a service into an environment and removes it when that deployment is deleted.',
          'A redeploy lands on the server the service already has in that environment.',
        ],
        terms: ['server', 'serverType', 'deployment', 'provisionerStatus', 'health'],
      }),
      tab: {
        sbom: 'SBOM',
        maintenance: 'Maintenance',
      },
      tabHelp: {
        maintenance: help({
          summary: 'Whether this server runs the kernel it has installed.',
          body: [
            'Solidblocks asks the server every 12 hours, and after each update, which kernel it runs and which kernel it has installed. An update that installs a new kernel takes effect only after a reboot. The server never reboots itself.',
          ],
          terms: ['server'],
        }),
        sbom: help({
          summary: 'The software this server has installed, as its newest scan reports it.',
          body: [
            'The server scans itself after it installs updates and sends the list to Solidblocks. Search by package name, version or package URL to find out whether a server carries a given package.',
          ],
          terms: ['sbom', 'server'],
        }),
        activityLog: help({
          summary: 'What Solidblocks did to this server.',
          body: [
            'Every reconcile run of the server writes here: the creation, each update of its roles, and its removal.',
          ],
          terms: ['server', 'provisionerStatus'],
        }),
      },
      sbom: {
        description:
          'The software this server has installed, as its newest scan reports it. Search by ' +
          'package name, version or package URL.',
        searchPlaceholder: 'Search packages',
        errorText: 'Could not load the packages.',
        emptyText: 'No packages yet. The server has not reported a scan so far.',
        emptySearchText: 'No package matches your search.',
        scanned: 'Scanned',
        column: {
          name: 'Package',
        },
      },
      maintenance: {
        description: 'Pedning maintenance actions for this server.',
        errorText: 'Could not load the maintenance state.',
        notChecked:
          'The server was not checked yet. Solidblocks checks it after the start and every 12 hours.',
        notInstalled:
          'The server cannot be checked, because needrestart is not installed. Solidblocks installs it the next time it updates the server.',
        failed: 'The last check of the server failed. Solidblocks tries again with the next check.',
        rebootRequired: 'The server has pending updates that require a reboot.',
        currentKernel: 'Current kernel',
        expectedKernel: 'Expected kernel',
        /** The trigger shows for a server that needs a restart in an environment without a window. */
        trigger: 'Trigger maintenance',
        triggering: 'Requesting...',
        triggered: 'Restart requested. Solidblocks checks the server again and then restarts it.',
        triggerFailed: 'Could not request the restart.',
        restarting: 'The server is being restarted.',
        /** Follows the reboot message, then the next window of the environment. */
        rebootInWindow: 'It will be rebooted in the next maintenance window:',
        /** Follows the reboot message without a window; the link opens the environment's window tab. */
        noWindowBefore: 'No maintenance window is defined, define one at',
        noWindowLink: "the environment's maintenance window",
        noWindowAfter: 'or trigger the reboot manually.',
        yourTime: 'your time',
      },
    },
  },
  services: {
    connect: {
      description: 'Connect to this service from your local machine with blcks-cli.',
      errorText: 'Could not load the connect details.',
      command: 'Run this',
      copyCommand: 'the connect command',
      notConnectable:
        'This service type is served through Solidblocks and runs on no server of its own, ' +
        'so there is nothing to connect a tunnel to.',
      ports: {
        title: 'Ports',
        one: 'This service exports exactly one port for blcks-cli.',
        several:
          'This service exports more than one port. Name the one you want to connect to with --port.',
        column: {
          port: 'Port',
          description: 'Description',
        },
      },
      devices: {
        title: 'Devices',
        description: 'The devices that can reach your services.',
        errorText: 'Could not load the devices.',
        emptyText:
          'No devices yet. The first "blcks-cli connect" enrolls the local machine it runs on as a device.',
        /** The row's action. The ellipsis says a confirmation follows. */
        remove: 'Remove...',
        removeTitle: 'Remove {device}',
        removeIntro:
          'This removes the device from your account. It can no longer connect to your services once each server has been updated.',
        /** What a refused removal says when the response carries no message of its own. */
        removeFailed: 'Could not remove the device.',
        column: {
          device: 'Device',
          address: 'Address',
          lastSeen: 'Last used',
        },
      },
    },
    list: {
      title: 'Services',
      subtitle:
        'A service describes what you want to run: an application, a static website or a PostgreSQL service. It has no server and no address of its own yet. Create a service here, then deploy it into an environment to bring it online.',
      errorText: 'Could not load services.',
      emptyText: 'No services yet. Create your first one.',
      action: 'Create service',
    },
    listOverview: {
      subtitle: 'what you run: applications, static websites and PostgreSQL services',
      count: plural({ one: '{count} managed service', other: '{count} managed services' }),
    },
    wizard: {
      title: 'Create service',
      subtitle: 'Select the service type you want to create. You add the details in the next step.',
      errorText: 'Could not load the service configuration.',
      submit: 'Create service',
      validateFailed: 'Could not validate the step.',
      failed: 'Could not create the service.',
    },
    /**
     * Texts of the service configuration the controller serves, by type - see
     * {@link ConfigurationTexts}. English is what the controller sends, so this map is empty:
     * a locale states only what differs.
     */
    configuration: {} as ConfigurationTexts,
    editor: {
      /** The browser tab of the editor; {name} is the service. */
      pageTitle: 'Edit {name}',
      back: 'Back to overview',
      failed: 'Could not update the service.',
    },
    exports: {
      action: 'Create takeout',
      description:
        'Take the data out as a zip archive. Preparing one takes a while; the archive is deleted after a few days.',
      /** Header of the environment menu the button opens: what the export is taken of. */
      fromEnvironment: 'From environment',
      pendingHint: 'A takeout is already running.',
      errorText: 'Could not load the takeouts.',
      emptyText: 'No takeouts yet.',
      column: {
        export: 'Takeout',
        size: 'Size',
        expires: 'Expires',
      },
      download: 'Download',
      createFailed: 'Could not start the takeout.',
      downloadFailed: 'Could not download the archive.',
      notFinished: 'The takeout is not finished yet.',
      gone: 'The archive has expired and is no longer available.',
      notFound: 'The takeout no longer exists.',
    },
    metrics: {
      window: 'Window',
      /**
       * The windows a metrics tab offers, by the key the metrics config names them with. The
       * config carries a label of its own, which is what a key that is not here falls back to.
       */
      windows: {
        '15m': '15 minutes',
        '1h': '1 hour',
        '6h': '6 hours',
        '12h': '12 hours',
        '24h': '24 hours',
        '7d': '7 days',
        '30d': '30 days',
      },
      errorText: 'Could not load the metrics.',
      noReadings: 'This server has reported no metrics yet.',
      /** The rollouts made inside the window: a line across every chart. */
      markers: {
        /** Caption of the line on the chart. */
        label: 'v{version}',
        /** A tooltip line of the bucket the rollout landed in. */
        tooltip: 'Deployed v{version} at {time}',
      },
      line: {
        used: 'used',
        received: 'received',
        transmitted: 'transmitted',
        committed: 'committed',
        live: 'live',
        daemon: 'daemon',
        loaded: 'loaded',
      },
    },
    deploy: {
      action: 'Deploy...',
      /** Header of the environment menu the button opens: where the deployment goes. */
      toEnvironment: 'To environment',
      title: 'Deploy {service} to {environment}',
      intro: 'This deploys version {version}, which is what the environment runs afterwards.',
      errorText: 'Could not load the environments.',
      emptyText: 'There are no environments to deploy into.',
      upToDate: 'up to date',
      first: 'first deployment',
      /** The environment's rollout is being undeployed; nothing can be deployed there yet. */
      deleting: 'deleting',
      serverTypesError: 'Could not load the server types.',
      serverTypeHint: 'The service has never run here, so this deployment brings its server.',
      chooseServerType: 'Select a server type',
      submit: 'Deploy version {version}',
      submitting: 'Deploying...',
      deployed: 'Version {version} is on its way to environment {environment}.',
      failed: 'Could not deploy the service.',
      allDeployments: 'Go to deployments',
    },
    rotateSecrets: {
      action: 'Rotate secrets...',
      /** Header of the environment menu the button opens: where the secrets belong. */
      inEnvironment: 'In environment',
      /** What the menu says when the environments behind it could not be read. */
      errorText: 'Could not load the environments.',
      title: 'Rotate the secrets of {service} in {environment}',
      intro: 'This regenerates every secret the service keeps in this environment.',
      /** What a type whose secrets live on its machine costs; the rotation reaches it on the next deployment. */
      warningOnDeploy:
        'Anything that connects with the current credentials keeps working until you deploy the new version.',
      /** What a page costs: its credentials publish through Solidblocks itself, so the old ones stop at once. */
      warningImmediate:
        'The current publish credentials stop working immediately. Update the deployment target in your site configuration before you publish again.',
      neverDeployed: 'never deployed here',
      notRunning: 'not running',
      emptyText: 'There are no environments to rotate secrets in.',
      submit: 'Rotate secrets',
      submitting: 'Rotating...',
      rotated: 'The secrets of {environment} were rotated. Version {version} carries them.',
      deployHint:
        'What runs there still uses the secrets it was deployed with. Deploy the new version to put the new ones in place.',
      failed: 'Could not rotate the secrets.',
    },
    delete: {
      title: 'Delete {service}',
      intro:
        'This removes the service from your account. You can delete a service only after each deployment of it is deleted and its servers are gone.',
      failed: 'Could not delete the service.',
    },
    view: {
      subtitle:
        'A service describes what you run. Deploy a version of it into an environment to bring it online.',
      errorText: 'Could not load the service.',
      notFound: 'Service not found.',
      edit: 'Edit',
      history: 'Older version',
      actions: 'Service actions',
      help: help({
        summary:
          'A service is what you run. Its configuration is versioned, and each environment runs one version of it.',
        body: [
          'Edit changes the configuration and saves it as a new version; changes are not live until you deploy that version. Deploy rolls a version out into one environment.',
          'The tabs depend on the service type: a website is published, a PostgreSQL instance has backups, a service on a server of its own has logs and a tunnel. A tab that reads one environment asks you to select it at the top.',
          'The older version button opens the page of the version before this one.',
        ],
        terms: ['service', 'serviceType', 'deployment', 'environment', 'link'],
      }),
      /** Help for every tab of every type's view, by the tab's path as registered in service-tabs.ts. */
      tabHelp: {
        configuration: help({
          summary: 'The configuration of the version this page shows, as it was saved.',
          body: [
            'This is what a deployment of this version rolls out. To change anything, use Edit, which saves a new version and leaves this one as it is.',
          ],
          terms: ['service', 'deployment'],
        }),
        publish: help({
          summary: 'How to publish content into the backing bucket for a static website.',
          body: [
            'Select the environment, add the deployment target shown here to your site configuration and publish with hugo deploy, using the credentials of that environment. Any S3 client works the same way.',
          ],
          terms: ['environment', 'domain'],
        }),
        endpoints: help({
          summary: 'Where this service is reached in the selected environment.',
          body: [
            'A PostgreSQL instance is reached at a host and a port, with an account. An application and a website are reached at the addresses they are served on. A service that runs nowhere yet has no endpoints.',
          ],
          terms: ['environment', 'domain'],
        }),
        connect: help({
          summary: 'Reach the server of this service from your local machine with blcks-cli.',
          body: [
            'The command opens a tunnel to a port the service exports in the selected environment. The first connect enrolls your local machine as a device; the devices of your account are listed below the command and can be removed here.',
          ],
          terms: ['server', 'environment'],
        }),
        logs: help({
          summary:
            'The log lines the server of this service wrote in the selected environment, newest last.',
          body: [
            'The tab reads the last seven days and follows new lines while it is open. If loading fails, use the refresh button to try again.',
          ],
          terms: ['server', 'environment'],
        }),
        metrics: help({
          summary: 'Metrics of this service in the selected environment, over a window of time.',
          body: [
            'A service on a server of its own shows the metrics of that server: CPU, memory, disk and, for a Java service, the JVM. A website shows its traffic instead. Select the environment and the window at the top.',
            'A dashed line across the charts marks a deployment made in the window. The row above the charts names each one and links to it.',
          ],
          terms: ['server', 'environment'],
        }),
        backups: help({
          summary:
            'The backups this PostgreSQL instance wrote into the bucket of the selected environment.',
          body: [
            'The first backup is taken at the end of a deployment, later ones on a schedule. A backup belongs to the environment it was taken in, so the list changes with the selected environment.',
          ],
          terms: ['environment', 'server'],
        }),
        exports: help({
          summary: 'Take the data this service holds in an environment with you, as a zip archive.',
          body: [
            'Select the environment in the menu of the takeout button. A takeout is prepared in the background and can take a while. The archive is kept for a few days and then deleted, so download it soon after it is finished.',
          ],
          terms: ['environment', 'deployment'],
        }),
        activityLog: help({
          summary: 'What changed on this service and on each of its deployments.',
          body: [
            'Every saved version, every deployment and every reconcile run writes here. Select an environment to read the entries of one deployment alone.',
          ],
          terms: ['service', 'deployment', 'provisionerStatus'],
        }),
      },
      artifact: {
        sha256: 'SHA-256',
        /** The generations could not be listed, so the file and its checksum read `-`. */
        errorText: 'Could not load the uploaded files, so the file and its checksum are not shown.',
      },
      link: {
        unknownService: 'unknown service',
        /** The targets or their variables could not be read, so the link rows say neither. */
        errorText:
          'Could not load the linked services, so their names and variables are not shown.',
      },
    },
  },
  dynamicForm: {
    // The title comes from the server, so it is filled in rather than concatenated -
    // German puts the verb after it ("… hinzufügen").
    addItem: 'Add {title}',
    noEntries: 'No entries yet.',
    /**
     * A control the frontend has no implementation for. The reader can do nothing about it, thus
     * the text says only that, and the type goes to `console.error` for whoever can.
     */
    noCustomControl: 'This field cannot be shown.',
    /** On an item card whose fields do not pass; the form cannot be saved while it stands. */
    invalidItem: 'Incomplete – remove it or add it again.',
    /** Beside a disabled add button: the list holds as many items as the server takes. */
    atMaxItems: 'No more than {count} can be added.',
    /**
     * The list holds fewer items than the server takes. Shown rather than blocking the delete
     * button: with a maximum of one item, an item can only be replaced by removing it first.
     */
    belowMinItems: 'At least {count} must be in the list before this can be saved.',
    removeEntry: 'Remove entry',
    /** An upload or link field on a service that is not created yet: it needs the service's id. */
    needsService: 'Available once the service has been created.',
    artifact: {
      empty: 'Nothing uploaded yet.',
      loadFailed: 'Could not load the uploaded files.',
      upload: 'Upload a file',
      uploading: 'Uploading...',
      uploadFailed: 'Could not upload the file.',
      /**
       * Names one upload in the list of them. It counts uploads, not the configuration versions
       * of the service, thus it does not say "version": the two would read alike and mean
       * different things.
       */
      generation: 'Upload {generation}',
      tooLarge: 'The file is larger than {size}.',
      wrongType: 'Only these file types can be uploaded: {accept}.',
    },
    entityList: {
      /** As `noCustomControl`: the entity kind goes to `console.error`, not to the reader. */
      noSource: 'This list cannot be shown.',
      loadFailed: 'Could not load the entries for {label}.',
    },
    environmentEntityList: {
      pickEntity: 'Select an entry...',
      pickEnvironment: 'Select an environment...',
      loadFailed: 'Could not load the entries.',
    },
    /** The typed key and value editor. */
    typedKeyValue: {
      /** Beside a disabled Add: every key the option offers has a row. */
      allKeysUsed: 'Every key is set already.',
    },
    serviceLink: {
      empty: 'No links yet.',
      add: 'Add link',
      remove: 'Remove link',
      pickService: 'Select a service...',
      groups: 'Variables',
      groupsHint: 'Select the variable groups the application gets.',
      noGroups: 'This service offers no variables.',
      loadFailed: 'Could not load the services.',
      groupsFailed: 'Could not load the variables of this service.',
      secret: 'secret',
      confirm: 'Link',
      /** Beside a disabled Add link: no service of a type this option links to exists yet. */
      noneToLink: 'There is no {types} service to link yet. Create one first.',
      /** Beside a disabled Add link: every service that can be linked is linked already. */
      allLinked: 'Every service that can be linked is linked already.',
      /** Shown when Link is selected before the choice is complete. */
      required: 'Select a service and at least one variable group.',
    },
  },
};

export type Messages = typeof en;
