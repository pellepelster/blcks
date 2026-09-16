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
 * Messages hold words only. A decorative glyph (`+`, `×`, `←`, `→`, `✎`) stays in the template.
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
    loading: 'Loading…',
    cancel: 'Cancel',
    close: 'Close',
    yes: 'Yes',
    no: 'No',
    add: 'Add',
    remove: 'Remove',
    save: 'Save',
    saving: 'Saving…',
    creating: 'Creating…',
    select: 'Select…',
    back: 'Back',
    continue: 'Continue',
    refresh: 'Refresh',
    checking: 'Checking…',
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
      value: 'Value',
      created: 'Created',
      updated: 'Updated',
      version: 'Version',
      environment: 'Environment',
      environments: 'Environments',
    },
    /** Heading of the per-environment rollup on a service's overview panel. */
    deployedIn: 'Deployed in',
    notDeployed: 'Not deployed anywhere yet.',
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
    /** The heading of a service view; see `serviceTitle`. */
    serviceTitle: '{type} service {name} version {version}',
    /** The heading of a type's own list; see `serviceListTitle`. */
    serviceListTitle: '{type} services',
    serviceType: {
      'java-spring': 'Java Spring',
      'postgresql-standalone': 'PostgreSQL',
      pages: 'Pages',
    },
    healthValue: {
      healthy: 'healthy',
      /** The type takes no readings at all; the backend sends this, see `reportedHealth`. */
      not_checked: 'not checked',
      unhealthy: 'unhealthy',
      unknown: 'unknown',
      // per-DNS-record health on the domain verify tab
      OK: 'OK',
      MISSING: 'MISSING',
      MISMATCH: 'MISMATCH',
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
        text: 'A place where your services run. An environment holds its own servers, secrets, backups and logs. Every account starts with a default environment.',
      },
      service: {
        title: 'Service',
        text: 'The thing you run: an application, a static website or a database. A service has a type and a configuration, and each saved configuration is a version.',
      },
      serviceType: {
        title: 'Service type',
        text: 'The kind of a service: Pages for static websites, Java Spring for Spring Boot applications, PostgreSQL for databases. The type decides which tabs a service has.',
      },
      link: {
        title: 'Link',
        text: 'A connection from one service to a second service of your account. The service that links gets environment variables that reach the target. Both must run in the same environment.',
      },
      deployment: {
        title: 'Deployment',
        text: 'One rollout of one version of a service into one environment. A newer deployment replaces the older one, which stays as history.',
      },
      activeDeployment: {
        title: 'Active deployment',
        text: 'The deployment of a service that no newer one replaced. It is what the service runs now in that environment.',
      },
      serviceEnvironment: {
        title: 'Service environment',
        text: 'A service as it exists in one environment. It keeps what stays the same across rollouts: which machines the service runs on, and its secrets there.',
      },
      server: {
        title: 'Server',
        text: 'A machine at a provider. The first deployment of a service into an environment creates its server, and the delete of the deployment removes it again.',
      },
      serverType: {
        title: 'Server type',
        text: 'The size of a machine: its CPUs, memory and disk. You choose it when a deployment brings a new machine.',
      },
      domain: {
        title: 'Domain',
        text: 'One of your own addresses. A domain points at one service in one environment, and blcks checks its DNS records for you.',
      },
      sbom: {
        title: 'SBOM',
        text: 'The list of the software a machine has installed. The machine scans itself after it installs updates and sends the list to blcks.',
      },
      provisionerStatus: {
        title: 'Provisioner status',
        text: 'What blcks is doing to a thing right now: idle when nothing is to do, pending or working while it changes something, error when the last change failed.',
      },
      health: {
        title: 'Health',
        text: 'Whether a thing answers: healthy, unhealthy, or not checked for a type that takes no readings. Health says nothing about work in progress; the provisioner status does.',
      },
    } satisfies Glossary,
  },
  sideBar: {
    section: 'Manage',
    home: 'Home',
    services: 'Services',
    pages: 'Pages',
    domains: 'Domains',
    deployments: 'Deployments',
    servers: 'Servers',
    environments: 'Environments',
    javaSpring: 'Java Spring',
    postgresql: 'PostgreSQL',
    activityLog: 'Activity log',
    cli: 'CLI',
    logout: 'Log out',
  },
  landing: {
    register: 'Register',
    registerTitle: 'Create your account',
    registerText:
      'Managed services without the busywork, with a human when you need one. Publish static sites with a single hugo deploy, spin up managed PostgreSQL databases, or bring your own workloads - on your own domains with automatic HTTPS. Backups, monitoring and updates are always included, and your data stays yours: export everything and leave whenever you want. Create a free account and have your first service online in minutes.',
    login: 'Log in',
    loginTitle: 'Welcome back',
    loginText: 'Log in if you already have an account.',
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
      'Start with a service, which describes what you want to run. Add an environment, which is where it runs. A deployment then puts one version of that service into the environment and keeps it running.',
  },
  register: {
    title: 'Register',
    success: 'Registered {name} ({email}). Follow the link in the email to set your password.',
    // The account is there; only the email is not. Says what to do about it rather than
    // reading as a failure, because registering again would only find the name taken.
    mailPending:
      'Registered {name} ({email}), but the email with the activation link could not be sent. Ask for it again below.',
    noMail: 'No email? Ask for it again:',
    resend: 'Send the email again',
    resending: 'Sending…',
    // Says nothing about whether the address is known here, which is what the endpoint answers.
    resent: 'The activation link is on its way.',
    resendFailed: 'The email could not be requested.',
    name: 'Name',
    // The address itself is rendered next to this in the template, so that the code
    // styling and the `<name>`/`<root_domain>` placeholders stay out of the catalogs.
    nameHint: 'The name determines the address for all services that do not use a custom domain:',
    email: 'Email',
    submit: 'Register',
    submitting: 'Submitting…',
    back: 'Back to home',
    failed: 'Registration failed.',
  },
  activityLog: {
    list: {
      title: 'Activity log',
      subtitle:
        'Everything that happened in this account, newest first. Use it to check what a deployment did or when something went wrong.',
      errorText: 'Could not load the activity log.',
      emptyText: 'No activity yet.',
      column: {
        time: 'Time',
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
      subtitle: 'What changed on this service and on each of its deployments, newest first.',
      /** The picker's first choice: the whole service, which is where a reader starts. */
      allEnvironments: 'all',
    },
    deployment: {
      subtitle: 'What changed on this deployment, newest first.',
    },
    server: {
      subtitle: 'What changed on this server, newest first.',
    },
  },
  cli: {
    title: 'CLI',
    subtitle: 'Command line tooling to interact with blcks',
    /** What the tool is for, before the reader decides to download it. */
    intro:
      'The CLI opens a port on your machine and sends what it receives through a tunnel to the machine the service runs on. Download the binary for your machine, install it, and log in with it.',
    archLabel: 'Architecture',
    /** Names the tab bar that selects the operating system the instructions are for. */
    platformLabel: 'Operating system',
    /** Above the download links; the commands below them are for the selected architecture. */
    downloadHint: 'Download the binary for your machine:',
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
      title: 'Environments',
      subtitle: 'environments where your services can be deployed to',
      count: plural({ one: '{count} environment', other: '{count} environments' }),
      errorText: 'Could not load environments.',
      emptyText: 'No environments yet.',
      action: 'Add environment',
    },
    list: {
      title: 'Environments',
      subtitle:
        'An environment is where your services run. Multiple environments can be used to support your software development lifecycle. Each environment keeps its own servers, backups, secrets and logs.',
      action: 'Add environment',
      errorText: 'Could not load environments.',
      emptyText: 'No environments yet.',
      column: {
        resourceId: 'Resource ID',
      },
    },
    add: {
      title: 'Add environment',
      label: 'Environment name',
      description:
        'Lowercase letters, digits and hyphens, starting with a letter. It cannot be changed later.',
      submit: 'Add environment',
      submitting: 'Adding…',
      invalidFormat:
        'Must start with a letter and contain only lowercase letters, digits and hyphens.',
      failed: 'Could not add the environment.',
      help: help({
        summary:
          'The name identifies the environment in the console, in the CLI and in the names of its machines.',
        body: [
          'Choose a short word that says what the environment is for, such as staging or production. blcks stores the name in lowercase and uses it in the names of the servers it creates, so it cannot be changed later.',
          'How many environments an account can have is a setting of the installation. A create that reaches the limit is refused with a message that says so.',
        ],
        terms: ['environment'],
      }),
    },
    view: {
      subtitle:
        'One environment, with its own servers, backups, secrets and logs. Below you see what is deployed into it and the servers it runs on.',
      errorText: 'Could not load the environment.',
      help: help({
        summary:
          'An environment is a place where your services run, with servers, secrets, backups and logs of its own.',
        body: [
          'Your account starts with a default environment. Add more to keep things apart, for example a staging and a production environment. The name is all you choose; the keys, the certificate authorities and the backup bucket come with it.',
          'A service reaches an environment through a deployment. The first deployment of a service into an environment brings a server, and the delete of the deployment removes it again.',
        ],
        terms: ['environment', 'deployment', 'server'],
      }),
      tab: {
        activeDeployments: 'Active deployments',
      },
      tabHelp: {
        activeDeployments: help({
          summary: 'The machines of this environment and the services that run on each of them.',
          body: [
            'A machine that carries no service stays in the list, because it is still part of the environment. A service that runs on no machine of its own, such as a static website, is listed below the machines.',
          ],
          terms: ['activeDeployment', 'server'],
        }),
      },
      activeDeployments: {
        description:
          'The machines of this environment and the services that run on each of them. A machine ' +
          'that carries no service stays in the list, because it is still part of the environment.',
        errorText: 'Could not load what runs in the environment.',
        emptyText:
          'Nothing runs in this environment yet. The first deployment of a service into it brings a server.',
        /** The row of a machine that no service is deployed on. */
        noDeployments: 'Nothing deployed',
        /** Heading of the group of services that run on no machine of the environment. */
        withoutServer: 'Without a server',
        withoutServerHint:
          'These services are served through the blcks ingress and run on no machine of their own.',
        column: {
          server: 'Server',
        },
      },
    },
  },
  deployments: {
    delete: {
      action: 'Delete…',
      title: 'Delete {service} from {environment}',
      intro:
        'This removes the service from the environment and destroys the machine it runs on. The removal runs in the background and shows as deleting until it is done.',
      submit: 'Delete',
      submitting: 'Deleting…',
      failed: 'Could not delete.',
      /** The action bar's word for a deployment whose removal was asked for and runs. */
      deleting: 'deleting',
      deleted: 'deleted',
    },
    view: {
      subtitle:
        'One version of a service, running in one environment. This page shows how it is doing and which machine it runs on.',
      errorText: 'Could not load the deployment.',
      help: help({
        summary: 'A deployment is one version of a service, rolled out into one environment.',
        body: [
          'The overview says which version runs, what blcks is doing to it and whether it answers. A newer deployment of the same service into the same environment replaces this one, which then stays as history.',
          'Delete removes the service from the environment: the rollout is taken off its machine, and the machine goes with it. The service itself and its configuration stay, and you can deploy it again.',
          'The delete is refused while a second service links to this one in the same environment. Undeploy or unlink that service first.',
        ],
        terms: [
          'deployment',
          'activeDeployment',
          'serviceEnvironment',
          'provisionerStatus',
          'health',
        ],
      }),
      tab: {
        logs: 'Logs',
        metrics: 'Metrics',
        // two service types carry this tab, so the label is neither one's
        endpoints: 'Endpoints',
        exports: 'Exports',
        activityLog: 'Activity log',
      },
      /** Help for every tab a deployment can carry, including the ones that reuse a service label. */
      tabHelp: {
        publish: help({
          summary: 'How the content of this website gets into the bucket of this environment.',
          body: [
            'Add the deployment target shown here to your site configuration and publish with hugo deploy, using the credentials of this environment. Any S3 client works the same way. The keys are made with the first deployment, so there is nothing to publish to before it.',
          ],
          terms: ['deployment', 'domain'],
        }),
        logs: help({
          summary: 'The log lines the machine of this rollout wrote, newest last.',
          body: [
            'The tab reads the last seven days and follows new lines while it is open. Use the refresh button to read again after a failed tick.',
          ],
          terms: ['deployment', 'server'],
        }),
        metrics: help({
          summary: 'Readings of this rollout over a window of time.',
          body: [
            'A service on a machine of its own shows the readings of that machine: CPU, memory, disk and, for a Java service, the JVM. A website shows the traffic of the environment instead. Pick the window at the top.',
            'A dashed line across the charts marks a deployment made in the window. The row above the charts names each one and links to it.',
          ],
          terms: ['deployment', 'server'],
        }),
        endpoints: help({
          summary: 'Where this rollout is reached.',
          body: [
            'A database answers with a host, a port and an account. An application and a website answer with the addresses they are served on. The values are those of this environment alone.',
          ],
          terms: ['deployment', 'domain'],
        }),
        connect: help({
          summary: 'Reach the machine of this rollout from your own computer with the blcks CLI.',
          body: [
            'The command opens a tunnel to a port the service exposes. The first connect enrols your computer as a device; the devices of your account are listed below the command and can be removed here.',
          ],
          terms: ['deployment', 'server'],
        }),
        backups: help({
          summary:
            'The backups the database of this rollout wrote into the bucket of this environment.',
          body: [
            'The first backup is taken at the end of the rollout, later ones on a schedule. The list is read from the machine, so it is empty while the rollout is still running.',
          ],
          terms: ['deployment', 'environment'],
        }),
        exports: help({
          summary: 'Take the data this rollout holds with you, as a zip archive.',
          body: [
            'An export is prepared in the background and can take a while. The archive is kept for a few days and then deleted, so download it soon after it is finished. No export runs while the deployment is being deleted.',
          ],
          terms: ['deployment'],
        }),
        activityLog: help({
          summary: 'What blcks did to this rollout, newest first.',
          body: [
            'Every reconcile run writes here: what it changed, what it could not change and why. Read this first when the provisioner status says error.',
          ],
          terms: ['deployment', 'provisionerStatus'],
        }),
      },
      exports: {
        description:
          'Export the data this deployment holds as a zip archive. Preparing one takes a while; the archive is deleted after a few days.',
      },
      logs: {
        errorText: 'Could not load the logs.',
        emptyText: 'No log lines in the last 7 days.',
        searchPlaceholder: 'Search messages…',
        live: 'Live',
        deploymentOnly: 'This deployment only',
        column: {
          version: 'Version',
          time: 'Time',
          level: 'Level',
          message: 'Message',
        },
      },
    },
    listOverview: {
      title: 'Deployments',
      subtitle: 'your services as they run right now, one version per environment',
      count: plural({ one: '{count} deployment', other: '{count} deployments' }),
      errorText: 'Could not load deployments.',
      emptyText: 'No deployments yet. Create your first one.',
      action: 'New deployment',
    },
    list: {
      title: 'Deployments',
      subtitle:
        'This is what runs right now. A deployment is one rollout of a service into an environment. It holds the configuration version you rolled out and creates the machine that runs it. Deploy a newer version of the same service to replace it.',
      errorText: 'Could not load deployments.',
      emptyText: 'No deployments yet. Create your first one.',
      action: 'New deployment',
      column: {
        service: 'Service',
        version: 'Version',
        environment: 'Environment',
      },
    },
    wizard: {
      title: 'New deployment',
      subtitle: 'Pick a service and an environment, and blcks rolls it out for you.',
      errorText: 'Could not load the deployment options.',
      step: {
        service: 'Service',
        version: 'Version',
        environment: 'Environment',
        server: 'Server',
      },
      selectService: 'Select a service',
      noServices: 'No services available. Create a service first.',
      selectVersion: 'Select a version',
      loadingVersions: 'Loading versions…',
      versionsErrorText: 'Could not load the versions of this service.',
      noVersions:
        'This service has no stored configuration versions - its current configuration will be deployed.',
      selectEnvironment: 'Select an environment',
      noEnvironments: 'No environments available.',
      defaultEnvironment: 'default',
      selectServerType: 'Select a server type for the new server',
      noServerTypes: 'No server types available.',
      currentServer:
        'This service is already deployed in this environment and stays on its server:',
      noServerAssigned: 'This deployment runs without a server.',
      submit: 'Create deployment',
      failed: 'Could not create deployment.',
    },
  },
  domains: {
    list: {
      title: 'Domains',
      subtitle:
        'Here you connect your own domains. Add a domain and point it at a service in an environment.',
      errorText: 'Could not load domains.',
      emptyText: 'No domains yet. Add your first one.',
      action: 'Add domain',
    },
    listOverview: {
      subtitle: 'your own addresses for your services',
      count: plural({ one: '{count} domain', other: '{count} domains' }),
    },
    view: {
      actions: 'Domain actions',
      subtitle:
        'This domain points at one service in one environment. Here you see what it serves and whether the address is set up correctly.',
      errorText: 'Could not load the domain.',
      help: help({
        summary: 'A domain is one of your own addresses, served by one service in one environment.',
        body: [
          'Add the domain here, then create the DNS records the Verify tab names at your DNS provider. blcks checks the records again and again, and the health of the domain says whether they are correct.',
          'Which website serves the domain is set in the configuration of that service, per environment. Delete removes the domain from your account; it stays yours at your DNS provider.',
        ],
        terms: ['domain', 'service', 'environment', 'health'],
      }),
      tab: {
        configuration: 'Configuration',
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
            'Create each record exactly as shown. A record is OK when it matches, MISSING when there is none, and MISMATCH when it points elsewhere. The check repeats on its own; a change at your DNS provider shows up after the next one.',
          ],
          terms: ['domain', 'health'],
        }),
      },
    },
    add: {
      title: 'Add domain',
      label: 'Domain name',
      description: 'A fully qualified domain name, e.g. example.com. It cannot be changed later.',
      submit: 'Add domain',
      submitting: 'Adding…',
      invalidFormat: "Must be a domain name like 'example.com'.",
      failed: 'Could not add the domain.',
      help: help({
        summary: 'The full name of the domain you own, as you would type it into a browser.',
        body: [
          'Write the name without a protocol and without a path: example.com or www.example.com. A subdomain is its own domain here; add each one you want to serve.',
          'blcks does not register domains. The domain has to exist at your DNS provider before its records can be verified.',
        ],
        terms: ['domain'],
      }),
    },
    delete: {
      action: 'Delete…',
      title: 'Delete {domain}',
      intro:
        'This removes the domain from your account. Services are not changed, but nothing is served on this address any more.',
      name: 'The name becomes free again, and anyone can register it afterwards. Add it again to get it back, if it is still free.',
      submit: 'Delete',
      submitting: 'Deleting…',
      failed: 'Could not delete the domain.',
    },
    configuration: {
      errorText: 'Could not load the domain.',
      immutable: 'The domain name is immutable.',
    },
    verify: {
      errorText: 'Could not load the verification state.',
      title: 'Verification',
      hint: 'Create these DNS records for the domain. The DNS is re-checked periodically.',
      found: 'Found',
      copyLabel: 'the {type} record value',
    },
  },
  javaSpring: {
    list: {
      title: 'Java Spring',
      subtitle:
        'Add Java Spring services and deploy them into an environment. blcks brings the machine and keeps the application running.',
      errorText: 'Could not load Java Spring services.',
      emptyText: 'No Java Spring services yet. Add your first one.',
      action: 'Add service',
    },
    view: {
      errorText: 'Could not load the Java Spring service.',
    },
    endpoints: {
      errorText: 'Could not load the endpoints.',
      servedAt: 'Served at',
      /** No public port, or a machine that has not reported its address yet. */
      noAddressText: 'No address yet. Make one port public on the configuration tab.',
      notDeployedText: 'This service is deployed nowhere, so there is no address to show.',
    },
    exports: {
      description:
        'Export what this service holds as a zip archive. Preparing one takes a while; the archive is deleted after a few days.',
    },
    version: {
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
      title: 'PostgreSQL',
      subtitle:
        'Your PostgreSQL services. Add one to get a managed database, then deploy it into an environment. blcks takes care of the server, the backups and the updates.',
      errorText: 'Could not load PostgreSQL services.',
      emptyText: 'No PostgreSQL services yet. Add your first one.',
      action: 'Add service',
      column: {
        version: 'Version',
      },
    },
    view: {
      errorText: 'Could not load the PostgreSQL service.',
    },
    exports: {
      description:
        'Export every database on this instance as a zip archive of dumps. The archive is deleted after a few days.',
    },
    backups: {
      description: 'What the instance has in its backup repository.',
      errorText: 'Could not read the backups.',
      /** No repository at all, which is not an empty repository. */
      notDeployed: 'This service is not deployed here, so there is no repository to read.',
      /** The service view answers for the whole service, where "here" names no environment. */
      notDeployedAnywhere:
        'This service is not deployed anywhere, so there is no repository to read.',
      emptyText: 'No backup yet. The first one is taken shortly after the instance is deployed.',
      /** The rollout is still running, so there is nothing on the machine to ask yet. */
      deploying:
        'This instance is still being deployed. Its first backup is taken at the end of the rollout.',
      /** Generic on purpose: what pgbackrest said is in the controller log, not on this screen. */
      repositoryProblem:
        'The backup repository of this instance cannot be read. Ask an operator to look at it.',
      running: 'a backup is running',
      failed: 'failed',
      /**
       * What the instance is asked to keep, which is not what it already holds: a repository
       * reaches its window one weekly backup at a time, so a young instance lists less than this.
       * Saying so here is what keeps a young repository from reading as a broken one.
       */
      recoveryWindow: plural({
        one: 'Backups are kept for {count} day. A new instance reaches that as its backups build up.',
        other:
          'Backups are kept for {count} days. A new instance reaches that as its backups build up.',
      }),
      type: { full: 'full', diff: 'differential', incr: 'incremental' },
      column: {
        label: 'Backup',
        type: 'Type',
        started: 'Started',
        finished: 'Finished',
        size: 'Database',
        repository: 'Stored',
      },
    },
    endpoints: {
      errorText: 'Could not load the endpoints.',
      host: 'Host',
      port: 'Port',
      database: 'Database',
      user: 'User',
      password: 'Password',
      jdbc: 'JDBC url',
      copyPassword: 'the password',
      copyJdbc: 'the jdbc url',
      way: { general: 'General' },
      describeGeneral: 'Connect to database "{database}" as the superuser.',
      describeDatabase: 'Connect to database "{database}" as the admin user.',
      notDeployed: 'The instance gets an address when the service is deployed.',
      /** Deployed here, but the machine has not reported its address yet. */
      noHost: 'The machine in this environment has not reported an address yet.',
    },
  },
  pages: {
    list: {
      title: 'Pages',
      subtitle:
        'Your pages. Add a page to publish a static website, upload your site, and blcks serves it with HTTPS. Connect one of your domains to serve it on your own address.',
      errorText: 'Could not load pages.',
      emptyText: 'No pages yet. Add your first one.',
      action: 'Add page',
    },
    view: {
      errorText: 'Could not load the page.',
    },
    endpoints: {
      errorText: 'Could not load the page.',
      servedAt: 'Served at',
      /** An environment the page is reachable in, but has not been rolled out to yet. */
      notDeployedText: 'Nothing is rolled out here yet, so the address answers a maintenance page.',
      /** An environment no name routes to: not the tenant's default, and no domain connected. */
      noAddressText:
        'No address yet. Connect a domain to this environment on the configuration tab.',
      emptyText: 'This page has no environments.',
      /** No rollout in any environment, so every address answers the maintenance page. */
      notDeployed: 'This page is not deployed anywhere, so no address serves it yet.',
    },
    exports: {
      description:
        'Export everything this page has published as a zip archive. Preparing one takes a while; the archive is deleted after a few days.',
    },
    metrics: {
      errorText: 'Could not load the metrics.',
      emptyText: 'No requests in the selected period.',
      /** No rollout anywhere, which is not a quiet period; see [emptyText]. */
      notDeployed:
        'This page is not deployed anywhere, so nothing was served and there is nothing to count.',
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
          other: 'Unrecognised',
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
          other: 'Unrecognised',
        },
      },
    },
    publish: {
      errorText: 'Could not load the page.',
      targetHint:
        'Publish this page with hugo deploy by adding this deployment target to your site configuration:',
      commandHint: "then publish with the page's S3 credentials:",
      copyTarget: 'the deployment target',
      copyCommand: 'the deploy command',
      /** Names the secret key for the show and hide actions of the deploy command. */
      secretKey: 'the secret key',
      credentialsErrorText: 'Could not load the publish keys.',
      /** The keys come with the first deployment into the environment, so there is none before. */
      notDeployed:
        'Deploy the page into this environment first. The publish keys are made with the first deployment.',
      /** No rollout in any environment, so there is no bucket and no key to publish with. */
      notDeployedAnywhere:
        'This page is not deployed anywhere, so there is nothing to publish to yet. Deploy it into an environment first.',
    },
  },
  servers: {
    listOverview: {
      title: 'Servers',
      subtitle: 'the machines that were created for your deployments',
      count: plural({ one: '{count} server', other: '{count} servers' }),
      errorText: 'Could not load servers.',
      emptyText: 'No servers yet. The first deployment of a service creates one.',
    },
    list: {
      title: 'Servers',
      subtitle:
        'These are the machines your deployments run on. The first deployment into an environment brings its server along. Open a server to see what runs on it and how it is doing.',
      errorText: 'Could not load servers.',
      emptyText: 'No servers yet. The first deployment of a service creates one.',
      column: {
        providerType: 'Provider type',
        serverType: 'Server type',
        cpu: 'CPU',
        memory: 'Memory',
        disk: 'Disk',
        deployment: 'Deployment',
      },
    },
    view: {
      subtitle: 'The machine one deployment runs on.',
      errorText: 'Could not load the server.',
      help: help({
        summary: 'A server is a machine at a provider, created for one deployment.',
        body: [
          'The overview names the provider, the server type and the size of the machine. blcks creates a server with the first deployment of a service into an environment and removes it when that deployment is deleted; you do not create or delete servers yourself.',
          'A redeploy lands on the machine the service already has in that environment. A machine that was destroyed is replaced by the next deployment, which then asks for a server type again.',
        ],
        terms: ['server', 'serverType', 'deployment', 'provisionerStatus', 'health'],
      }),
      tab: {
        sbom: 'SBOM',
        activityLog: 'Activity log',
      },
      tabHelp: {
        sbom: help({
          summary: 'The software this machine has installed, as its newest scan reports it.',
          body: [
            'The machine scans itself after it installs updates and sends the list to blcks. Search by package name, version or package URL to find out whether a machine carries a given package.',
          ],
          terms: ['sbom', 'server'],
        }),
        activityLog: help({
          summary: 'What blcks did to this machine, newest first.',
          body: [
            'Every reconcile run of the machine writes here: the creation, each update of its roles, and its removal. Read this first when the provisioner status says error.',
          ],
          terms: ['server', 'provisionerStatus'],
        }),
      },
      sbom: {
        description:
          'The software this machine has installed, as its newest scan reports it. Search by ' +
          'package name, version or package URL.',
        searchPlaceholder: 'Search packages',
        errorText: 'Could not load the packages.',
        emptyText: 'No packages yet. The machine has not reported a scan so far.',
        emptySearchText: 'No package matches your search.',
        scanned: 'Scanned',
        column: {
          name: 'Package',
          version: 'Version',
        },
      },
    },
  },
  services: {
    connect: {
      description: 'Connect to this service from your local machine with the blcks CLI.',
      errorText: 'Could not load the connect details.',
      command: 'Run this',
      copyCommand: 'the connect command',
      notConnectable:
        'This service type is served through the blcks ingress and runs on no machine of its own, ' +
        'so there is nothing to connect a tunnel to.',
      notDeployed: 'Deploy the service first. There is no machine to reach until then.',
      ports: {
        title: 'Ports',
        one: 'This service exposes one for the CLI.',
        several:
          'This service exports more than one port. Name the one you want to connect to with --port.',
        column: {
          name: 'Name',
          port: 'Port',
          description: 'Description',
        },
      },
      devices: {
        title: 'Devices',
        description: 'The devices that can reach your services.',
        errorText: 'Could not load the devices.',
        emptyText: 'No devices yet. The first `blcks connect` enrols the machine it runs on.',
        /** The row's action. The ellipsis says a confirmation follows. */
        remove: 'Remove…',
        removeTitle: 'Remove {device}',
        removeIntro:
          'This removes the device from your account. It can no longer connect to your services once each machine has been reconciled.',
        removeSubmit: 'Remove',
        removeSubmitting: 'Removing…',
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
        'A service describes what you want to run: an application, a static site or a database. It has no machine and no address of its own yet. Add a service here, then deploy it into an environment to bring it online.',
      errorText: 'Could not load services.',
      emptyText: 'No services yet. Create your first one.',
      action: 'New service',
    },
    listOverview: {
      title: 'Services',
      subtitle: 'what you run: applications, static sites and databases',
      count: plural({ one: '{count} managed service', other: '{count} managed services' }),
      errorText: 'Could not load services.',
      emptyText: 'No services yet. Create your first one.',
      action: 'New service',
    },
    wizard: {
      title: 'Create a new service',
      subtitle: 'Pick which service type you want to create. You add the details in the next step.',
      errorText: 'Could not load service configuration.',
      submit: 'Create service',
      validateFailed: 'Could not validate step.',
      failed: 'Could not create service.',
    },
    /**
     * Texts of the service configuration the controller serves, by type - see
     * {@link ConfigurationTexts}. English is what the controller sends, so this map is empty:
     * a locale states only what differs.
     */
    configuration: {} as ConfigurationTexts,
    editor: {
      errorText: 'Could not load the service.',
      notFound: 'Service not found.',
      back: 'Back to overview',
      failed: 'Could not update service.',
    },
    exports: {
      action: 'New export',
      /** Header of the environment menu the button opens: what the export is taken of. */
      fromEnvironment: 'From environment',
      pendingHint: 'An export is already running.',
      errorText: 'Could not load the exports.',
      emptyText: 'No exports yet.',
      column: {
        export: 'Export',
        size: 'Size',
        expires: 'Expires',
      },
      notDeployed: 'This service is not deployed anywhere, so there is nothing to export yet.',
      download: 'Download',
      createFailed: 'Could not start the export.',
      downloadFailed: 'Could not download the archive.',
      notFinished: 'The export is not finished yet.',
      gone: 'The archive has expired and is no longer available.',
      notFound: 'The export no longer exists.',
    },
    logs: {
      environment: 'Environment',
      notDeployed: 'This service is not deployed anywhere, so there is no log or metrics yet.',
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
      noReadings: 'This machine has reported no measurements yet.',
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
      action: 'Deploy…',
      /** Header of the environment menu the button opens: where the deployment goes. */
      toEnvironment: 'To environment',
      title: 'Deploy {service} to {environment}',
      intro: 'This deploys version {version}, which is what the environment runs afterwards.',
      errorText: 'Could not read the environments.',
      emptyText: 'There are no environments to deploy into.',
      upToDate: 'up to date',
      first: 'first deployment',
      /** The environment's rollout is being undeployed; nothing can be deployed there yet. */
      deleting: 'deleting',
      serverType: 'Server type',
      serverTypesError: 'Could not read the server types.',
      serverTypeHint: 'The service has never run here, so this deployment brings its machine.',
      chooseServerType: 'Choose a server type',
      submit: 'Deploy version {version}',
      submitting: 'Deploying…',
      deployed: 'Version {version} is on its way to environment {environment}.',
      failed: 'Could not deploy.',
      allDeployments: 'Go to deployments',
    },
    rotateSecrets: {
      action: 'Rotate secrets…',
      /** Header of the environment menu the button opens: where the secrets belong. */
      inEnvironment: 'In environment',
      title: 'Rotate the secrets of {service} in {environment}',
      intro: 'This re-generates every secret the service keeps in this environment.',
      /** What a type whose secrets live on its machine costs; the rotation reaches it on the next deployment. */
      warningOnDeploy:
        'Anything that connects with the current credentials keeps working until you deploy the new version.',
      /** What a page costs: its keys publish through blcks itself, so the old one stops at once. */
      warningImmediate:
        'The current publish key stops working immediately. Update the deployment target in your site configuration before you publish again.',
      neverDeployed: 'never deployed here',
      notRunning: 'not running',
      errorText: 'Could not read the environments.',
      emptyText: 'There are no environments to rotate secrets in.',
      submit: 'Rotate secrets',
      submitting: 'Rotating…',
      rotated: 'The secrets of {environment} were rotated. Version {version} carries them.',
      deployHint:
        'What runs there still uses the secrets it was deployed with. Deploy the new version to put the new ones in place.',
      failed: 'Could not rotate the secrets.',
    },
    delete: {
      action: 'Delete…',
      title: 'Delete {service}',
      intro:
        'This removes the service from your account. This is only possible when no deployment of the service runs or is being deleted, and its machines are destroyed.',
      submit: 'Delete',
      submitting: 'Deleting…',
      failed: 'Could not delete the service.',
    },
    view: {
      errorText: 'Could not load the service.',
      notFound: 'Service not found.',
      edit: 'Edit',
      history: 'Older version',
      actions: 'Service actions',
      help: help({
        summary:
          'A service is the thing you run. Its configuration is versioned, and each environment runs one version of it.',
        body: [
          'Edit changes the configuration and saves it as a new version; nothing runs differently until you deploy that version. Deploy rolls a version out into one environment. The overview lists each environment with the version it runs, what blcks is doing there and whether it answers.',
          'The tabs depend on the service type: a website is published, a database has backups, a service on a machine of its own has logs and a tunnel. A tab that reads one environment asks you to pick it at the top.',
          'The older version button opens the page of the version before this one.',
        ],
        terms: ['service', 'serviceType', 'deployment', 'environment', 'link'],
      }),
      /** The tabs of every type's view; which of them a type carries is stated in service-tabs.ts. */
      tab: {
        configuration: 'Configuration',
        publish: 'Publish',
        endpoints: 'Endpoints',
        connect: 'Connect',
        logs: 'Logs',
        metrics: 'Metrics',
        backups: 'Backups',
        exports: 'Exports',
        activityLog: 'Activity log',
      },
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
          summary: 'How the content of this website gets into the bucket of an environment.',
          body: [
            'Pick the environment, add the deployment target shown to your site configuration and publish with hugo deploy, using the credentials of that environment. Any S3 client works the same way. The keys are made with the first deployment, so there is nothing to publish to before it.',
          ],
          terms: ['environment', 'domain'],
        }),
        endpoints: help({
          summary: 'Where this service is reached in the picked environment.',
          body: [
            'A database answers with a host, a port and an account. An application and a website answer with the addresses they are served on. A service that runs nowhere yet has no endpoints.',
          ],
          terms: ['environment', 'domain'],
        }),
        connect: help({
          summary: 'Reach the machine of this service from your own computer with the blcks CLI.',
          body: [
            'The command opens a tunnel to a port the service exposes in the picked environment. The first connect enrols your computer as a device; the devices of your account are listed below the command and can be removed here.',
          ],
          terms: ['server', 'environment'],
        }),
        logs: help({
          summary:
            'The log lines the machine of this service wrote in the picked environment, newest last.',
          body: [
            'The tab reads the last seven days and follows new lines while it is open. Use the refresh button to read again after a failed tick.',
          ],
          terms: ['server', 'environment'],
        }),
        metrics: help({
          summary: 'Readings of this service in the picked environment, over a window of time.',
          body: [
            'A service on a machine of its own shows the readings of that machine: CPU, memory, disk and, for a Java service, the JVM. A website shows its traffic instead. Pick the environment and the window at the top.',
            'A dashed line across the charts marks a deployment made in the window. The row above the charts names each one and links to it.',
          ],
          terms: ['server', 'environment'],
        }),
        backups: help({
          summary: 'The backups this database wrote into the bucket of the picked environment.',
          body: [
            'The first backup is taken at the end of a rollout, later ones on a schedule. A backup belongs to the environment it was taken in, so the list changes with the picker.',
          ],
          terms: ['environment', 'server'],
        }),
        exports: help({
          summary: 'Take the data this service holds in an environment with you, as a zip archive.',
          body: [
            'Choose the environment in the menu of the export button. An export is prepared in the background and can take a while. The archive is kept for a few days and then deleted, so download it soon after it is finished.',
          ],
          terms: ['environment', 'deployment'],
        }),
        activityLog: help({
          summary: 'What changed on this service and on each of its deployments, newest first.',
          body: [
            'Every saved version, every deployment and every reconcile run writes here. Pick an environment to read the entries of one deployment alone. Read this first when a provisioner status says error.',
          ],
          terms: ['service', 'deployment', 'provisionerStatus'],
        }),
      },
      artifact: {
        sha256: 'SHA-256',
        /** The generations could not be listed, so the file and its checksum read `-`. */
        errorText: 'Could not read the uploaded files, so the file and its checksum are not shown.',
      },
      link: {
        unknownService: 'unknown service',
        /** The targets or their variables could not be read, so the link rows say neither. */
        errorText:
          'Could not read the linked services, so their names and variables are not shown.',
      },
    },
  },
  dynamicForm: {
    // The title comes from the server, so it is filled in rather than concatenated -
    // German puts the verb after it ("… hinzufügen").
    addItem: 'Add {title}',
    noEntries: 'No entries yet.',
    noCustomControl: 'No control registered for "{type}".',
    noItems: 'No items yet.',
    /** On an item card whose fields do not pass; the form cannot be saved while it stands. */
    invalidItem: 'Incomplete - remove it or add it again.',
    /** Beside a disabled add button: the list holds as many items as the server takes. */
    atMaxItems: 'No more than {count} can be added.',
    /**
     * The list holds fewer items than the server takes. Shown rather than blocking the delete
     * button: with a maximum of one item, an item can only be replaced by removing it first.
     */
    belowMinItems: 'At least {count} must be in the list before this can be saved.',
    removeEntry: 'Remove entry',
    removeItem: 'Remove item',
    artifact: {
      needsService: 'Available once the service has been created.',
      empty: 'Nothing uploaded yet.',
      loadFailed: 'Could not load the uploaded files.',
      upload: 'Upload a file',
      uploading: 'Uploading…',
      uploadFailed: 'Could not upload the file.',
      generation: 'Version {generation}',
      tooLarge: 'The file is larger than {size}.',
      wrongType: 'Only {accept} files can be uploaded.',
    },
    entityList: {
      noSource: "No entity source registered for '{entity}'.",
      loadFailed: 'Could not load {label}.',
    },
    environmentEntityList: {
      environment: 'Environment',
      pickEntity: 'Choose an entry…',
      pickEnvironment: 'Choose an environment…',
      loadFailed: 'Could not load the entries.',
    },
    serviceLink: {
      needsService: 'Available once the service has been created.',
      empty: 'No links yet.',
      add: 'Add link',
      remove: 'Remove link',
      service: 'Service',
      pickService: 'Choose a service…',
      groups: 'Variables',
      groupsHint: 'Tick the groups of variables the application is handed.',
      noGroups: 'This service offers no variables.',
      loadFailed: 'Could not load the services.',
      groupsFailed: 'Could not load the variables of this service.',
      secret: 'secret',
      cancel: 'Cancel',
      confirm: 'Link',
    },
  },
};

export type Messages = typeof en;
