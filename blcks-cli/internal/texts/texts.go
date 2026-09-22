// Package texts holds every word blcks-cli prints, so that a text is read and changed in one
// place rather than found among the code that prints it.
//
// What belongs here: what a command says about itself, the heading of a column, the label of a
// field and the help of a flag. What does not: the context an error is wrapped with, such as
// "reading %s: %w". That is a note for whoever reads a stack, not a text for a person, and moving
// it here would only put distance between it and the call it explains.
//
// A word more than one entity prints lives in [Common], so that a field has one word everywhere.
// The console does the same with its `common.column` catalog, and the two are compared in
// translations.yaml at the root of the repository.
//
// There is one catalog, [EN]. A second language would be a second [Texts] value, and the compiler
// would not report a field left out of it, so a test walks the value and fails on an empty string.
// Where a text takes a word from the caller it is a format string, which a second language could
// not reorder; see contrib/translations for what a translated CLI would need.
package texts

import "github.com/pellepelster/blcks/blcks-cli/internal/environment"

// Command is what a cobra command says about itself.
type Command struct {
	Short   string
	Long    string
	Example string
}

// Common is a word that more than one entity prints.
type Common struct {
	Name              string
	ResourceID        string
	ID                string
	Type              string
	ProvisionerStatus string
	Health            string
	Created           string
	Updated           string
	Environment       string
	Service           string
	Server            string
	Version           string
	Default           string
	DeletionRequested string
	Deleted           string
	// The help of a flag that selects an entity, which names the kind it selects.
	NameOf       string
	ResourceIDOf string
}

// Root is the command itself and the flags every command takes.
type Root struct {
	Command
	Version        Command
	FlagConfigHome string
	FlagVerbose    string
	// Takes the formats on offer, because only [output] knows them.
	FlagFormat string
}

type Auth struct {
	Command
	Login  Command
	Logout Command
	Whoami Command
	// The fields `whoami` prints beyond the environment, which is [Common.Environment].
	API     string
	User    string
	Account string
	Config  string
}

type Connect struct {
	Command
	FlagEnvironment string
	FlagPort        string
	FlagLocalPort   string
	FlagLocalHost   string
	FlagDeviceName  string
}

type Deployments struct {
	Command
	List                  Command
	Get                   Command
	ServiceType           string
	SupersededBy          string
	FlagActive            string
	FlagServiceName       string
	FlagServiceResourceID string
	FlagEnvironmentName   string
	FlagEnvResourceID     string
	FlagResourceID        string
	FlagVersion           string
}

type Domains struct {
	Command
	List Command
	Get  Command
}

type Environments struct {
	Command
	List Command
	Get  Command
}

type JavaSpring struct {
	Command
	UploadArtifact Command
	Artifact       string
	Generation     string
	Filename       string
	ContentType    string
	Size           string
	SHA256         string
	Referenced     string
	FlagNoProgress string
}

type ServerTypes struct {
	Command
	List         Command
	Provider     string
	ProviderType string
	VCPUs        string
	Memory       string
	Disk         string
}

type Services struct {
	Command
	List   Command
	Get    Command
	Deploy Command
	// The rollup `services get` prints: the heading, and the prefix of one environment's row.
	Environments      string
	EnvironmentPrefix string
	FlagType          string
	FlagServerType    string
}

// Texts is every word the CLI prints.
type Texts struct {
	Common       Common
	Root         Root
	Auth         Auth
	Connect      Connect
	Deployments  Deployments
	Domains      Domains
	Environments Environments
	JavaSpring   JavaSpring
	ServerTypes  ServerTypes
	Services     Services
}

// EN is the catalog the CLI prints from.
var EN = Texts{
	Common: Common{
		Name:              "name",
		ResourceID:        "resource id",
		ID:                "id",
		Type:              "type",
		ProvisionerStatus: "provisioner status",
		Health:            "health",
		Created:           "created",
		Updated:           "updated",
		Environment:       "environment",
		Service:           "service",
		Server:            "server",
		Version:           "version",
		Default:           "default",
		DeletionRequested: "deletion requested",
		Deleted:           "deleted",
		NameOf:            "The name of the %s",
		ResourceIDOf:      "The resource id of the %s",
	},
	Root: Root{
		Command: Command{
			Short: "Read, deploy and reach the services of a Solidblocks account",
			Long: "blcks-cli lets you work with Solidblocks managed services.\n\n" +
				"Every command but `auth login` and `version` needs a valid login: run `blcks-cli auth\n" +
				"login` once per machine and installation. `auth whoami` says whether there is one.\n" +
				"Run `blcks-cli <command> --help` for what one command does, its flags and examples.\n\n" +
				"What a command answers goes to stdout, and everything else - notes, progress,\n" +
				"warnings, errors - to stderr, so any command can be piped into another. Use\n" +
				"--format json to have a program read the answer: a list is a JSON array, one\n" +
				"entity is a JSON object in the shape of the API response, and an error is one\n" +
				"JSON object on stderr, {\"error\": \"<message>\", \"exit\": <code>}.\n\n" +
				"The exit code says what kind of thing went wrong:\n" +
				"  0  done, or a forward ended with ctrl-c\n" +
				"  1  failed: the backend refused, the network, a file\n" +
				"  2  usage: unknown command, flag or argument, or a bad --format or " + environment.Variable + "\n" +
				"  3  not logged in, or the session expired: run `blcks-cli auth login`\n" +
				"  4  nothing named what was asked for: no such service, environment, domain,\n" +
				"     deployment or server type",
			Example: "  blcks-cli auth login\n" +
				"  blcks-cli services list --format json\n" +
				"  blcks-cli services deploy --service-name app --environment default\n" +
				"  blcks-cli connect postgres-1",
		},
		Version: Command{
			Short: "Print the version of this binary",
			Long:  "Prints the revision this binary was built from.",
			Example: "  blcks-cli version\n" +
				"  blcks-cli version --format json",
		},
		FlagConfigHome: "Directory holding the device key and tokens (default ~/.config/blcks)",
		FlagVerbose:    "Log what the tunnel is doing",
		FlagFormat:     "How to render retrieved data: %s",
	},
	Auth: Auth{
		Command: Command{
			Short: "Log in, log out, and show current login",
			Long: "Connect your machine to Solidblocks. Every other command but `version` needs a\n" +
				"login. `login` creates it, `whoami` checks it, and `logout` ends it.",
			Example: "  blcks-cli auth login\n" +
				"  blcks-cli auth whoami --format json\n" +
				"  blcks-cli auth logout",
		},
		Login: Command{
			Short: "Log in to Solidblocks",
			Long: "Connect the CLI to Solidblocks: blcks-cli prints a URL and a code on stderr,\n" +
				"you approve it in a browser on any machine, and the session is stored for\n" +
				"this.\n" +
				"\n" +
				"It answers nothing on stdout. Exit code 0 means there is a session now.\n" +
				"Logging in again replaces the session; the device key is kept.",
			Example: "  blcks-cli auth login\n" +
				"  BLCKS_ENV=test blcks-cli auth login",
		},
		Logout: Command{
			Short: "End the current session",
			Long: "Ends the current session. The device key is kept, so connecting again after\n" +
				"signing back in does not enroll a second device.\n" +
				"\n" +
				"It answers nothing on stdout, and succeeds when there was no session to end.",
			Example: "  blcks-cli auth logout\n" +
				"  BLCKS_ENV=test blcks-cli auth logout",
		},
		Whoami: Command{
			Short: "Show current login",
			Long: "Show information about the current session. It checks that a session exists:\n" +
				"without one it fails with exit code 3.",
			Example: "  blcks-cli auth whoami\n" +
				"  blcks-cli auth whoami --format json\n" +
				"  BLCKS_ENV=test blcks-cli auth whoami",
		},
		API:     "api",
		User:    "user",
		Account: "account",
		Config:  "config",
	},
	Connect: Connect{
		Command: Command{
			Short: "Forward a local port to a service",
			Long: "Forwards a local port to a managed service. <service> is the name of the\n" +
				"service, as `services list` prints it. The command keeps running with the port\n" +
				"open until it is ended with ctrl-c, and then exits 0; run it in the background\n" +
				"to use the port from the same script.\n" +
				"\n" +
				"Side effects, on the first run only: a device key is created in the\n" +
				"configuration directory, and this device is added as a peer on the server of\n" +
				"the service, which takes a few seconds.\n" +
				"\n" +
				"When free the service's port number is chosen or a random one if already\n" +
				"taken, --local-port pins it to a specific port. --environment is needed only\n" +
				"when the service runs in more than one, and --port only when the service\n" +
				"exports more than one.",
			Example: "  blcks-cli connect postgres-1\n" +
				"  blcks-cli connect postgres-1 --local-port 15432\n" +
				"  blcks-cli connect app --environment staging --port metrics\n" +
				"  blcks-cli connect postgres-1 &  # then psql -h 127.0.0.1 -p 5432",
		},
		FlagEnvironment: "Environment the service runs in (only needed when it runs in more than one)",
		FlagPort:        "Which exported port to forward, by name (only needed when the service exports more than one)",
		FlagLocalPort:   "Local port to listen on (default the service's own port, else a free one)",
		FlagLocalHost:   "Local address to listen on",
		FlagDeviceName:  "How this machine is named in the device list (default user-hostname)",
	},
	Deployments: Deployments{
		Command: Command{
			Short: "Read the deployments of this account",
			Long: "Reads the deployments: each is one version of one service in one environment,\n" +
				"with the provisioner status of the server it went onto. `deployments get` is\n" +
				"what says whether it is running.",
			Example: "  blcks-cli deployments list --active\n" +
				"  blcks-cli deployments get --service-name app --environment default --format json",
		},
		List: Command{
			Short: "List the deployments of this account",
			Long: "Lists every deployment, newest first: the history, superseded deployments\n" +
				"included. Pass --active to show only the currently active deployments, and\n" +
				"--service-name or --environment (or their --*-resource-id forms) to filter on\n" +
				"service or on environment.",
			Example: "  blcks-cli deployments list\n" +
				"  blcks-cli deployments list --active --service-name app\n" +
				"  blcks-cli deployments list --environment default --format json | jq -r '.[] | .resourceId'",
		},
		Get: Command{
			Short: "Show one deployment",
			Long: "Shows one deployment. A deployment has no name, so it is named either by its\n" +
				"resource id, or by the service and the environment that holds it.\n" +
				"\n" +
				"The provisioner status and health fields say whether the deployment is running;\n" +
				"after a `services deploy`, poll this until they do. Exit code 4 when there is no\n" +
				"such deployment, service, environment or version.",
			Example: "  blcks-cli deployments get --service-name app --environment default\n" +
				"  blcks-cli deployments get --service-name app --environment default --version 3\n" +
				"  blcks-cli deployments get --resource-id d4n8r2w6y1jf --format json | jq -r .status",
		},
		ServiceType:           "service type",
		SupersededBy:          "superseded by",
		FlagActive:            "Show only active deployments",
		FlagServiceName:       "Show only deployments of the service with this name",
		FlagServiceResourceID: "Show only deployments of the service with this resource id",
		FlagEnvironmentName:   "Show only deployments in the environment with this name",
		FlagEnvResourceID:     "Show only deployments in the environment with this resource id",
		FlagResourceID:        "The resource id of the deployment",
		FlagVersion:           "Which deployment of that service into that environment (default the one running now)",
	},
	Domains: Domains{
		Command: Command{
			Short: "Read the domains of this account",
			Long: "Show the configured domains. Domains are created and verified in the console;\n" +
				"the CLI only reads them.",
			Example: "  blcks-cli domains list\n" +
				"  blcks-cli domains get --name example.com --format json",
		},
		List: Command{
			Short: "List the domains of this account",
			Long:  "Lists all domains.",
			Example: "  blcks-cli domains list\n" +
				"  blcks-cli domains list --format json",
		},
		Get: Command{
			Short: "Show one domain",
			Long: "Shows one domain, named by --name or --resource-id, one of the two. Exit code\n" +
				"4 when the account has none by that name.",
			Example: "  blcks-cli domains get --name example.com\n" +
				"  blcks-cli domains get --resource-id ph7k2m4x9q1c --format json",
		},
	},
	Environments: Environments{
		Command: Command{
			Short: "Read the environments of this account",
			Long: "Shows environments a service can be rolled out into. An environment is\n" +
				"provided to other commands by its name (--environment) or its resource id\n" +
				"(--env-resource-id).",
			Example: "  blcks-cli environments list\n" +
				"  blcks-cli environments get --name default --format json",
		},
		List: Command{
			Short: "List the environments of this account",
			Long:  "Lists every environment of the account.",
			Example: "  blcks-cli environments list\n" +
				"  blcks-cli environments list --format json | jq -r '.[].name'",
		},
		Get: Command{
			Short: "Show one environment",
			Long: "Shows one environment, named by --name or --resource-id. Exit code 4 when the\n" +
				"account has none by that name.",
			Example: "  blcks-cli environments get --name default\n" +
				"  blcks-cli environments get --resource-id d4n8r2w6y1jf --format json",
		},
	},
	JavaSpring: JavaSpring{
		Command: Command{
			Short: "Edit java-spring services of this account",
			Long: "Edit java-spring services. `services list --type java-spring` says which those\n" +
				"are.",
			Example: "  blcks-cli java-spring upload-artifact build/libs/app.jar --name app",
		},
		UploadArtifact: Command{
			Short: "Attach a new application archive to a java-spring service",
			Long: "Uploads a jar or a distribution to the java-spring service.\n" +
				"\n" +
				"A deployment already rolled out keeps the current archive until it is deployed\n" +
				"again with `services deploy`.\n" +
				"\n" +
				"Answers the stored artifact: its generation, size and sha256. Notes on what\n" +
				"happened and the progress bar go to stderr; the bar is drawn only on a\n" +
				"terminal, and --no-progress turns it off there too. Exit code 1 when the\n" +
				"service is not of type java-spring or the file cannot be read, 4 when the\n" +
				"account has no service by that name.",
			Example: "  blcks-cli java-spring upload-artifact build/libs/app.jar --name app\n" +
				"  blcks-cli java-spring upload-artifact app.jar --name app --format json | jq -r .generation\n" +
				"  blcks-cli java-spring upload-artifact app.jar --name app && blcks-cli services deploy --service-name app --environment default",
		},
		Artifact:       "artifact",
		Generation:     "generation",
		Filename:       "filename",
		ContentType:    "content type",
		Size:           "size",
		SHA256:         "sha-256",
		Referenced:     "referenced",
		FlagNoProgress: "Do not draw the progress bar",
	},
	ServerTypes: ServerTypes{
		Command: Command{
			Short: "Read the server types a service can be deployed to",
			Long: "Reads the kinds of server this account may deploy onto. The name is what\n" +
				"`services deploy --server-type` takes, on the first deployment of a service\n" +
				"into an environment.",
			Example: "  blcks-cli server-types list\n" +
				"  blcks-cli server-types list --format json",
		},
		List: Command{
			Short: "List the server types a service can be deployed to",
			Long: "Lists the server types this account can deploy onto.\n" +
				"\n" +
				"The name is what `services deploy --server-type` takes.",
			Example: "  blcks-cli server-types list\n" +
				"  blcks-cli server-types list --format json | jq -r '.[].name'",
		},
		Provider:     "provider",
		ProviderType: "provider type",
		VCPUs:        "vcpus",
		Memory:       "memory",
		Disk:         "disk",
	},
	Services: Services{
		Command: Command{
			Short: "Read and deploy services",
			Long: "Reads the services of the account and deploys one into an environment. A\n" +
				"service is created and configured in the console; the CLI reads it, uploads\n" +
				"what a java-spring service runs (`java-spring upload-artifact`), and deploys\n" +
				"it (`deploy`).",
			Example: "  blcks-cli services list --type java-spring\n" +
				"  blcks-cli services get --name app --format json\n" +
				"  blcks-cli services deploy --service-name app --environment default",
		},
		List: Command{
			Short: "List the services of this account",
			Long:  "Lists every service of the account.",
			Example: "  blcks-cli services list\n" +
				"  blcks-cli services list --type pages\n" +
				"  blcks-cli services list --format json | jq -r '.[] | select(.health != \"healthy\") | .name'",
		},
		Get: Command{
			Short: "Show one service",
			Long: "Shows one service, named by --name or --resource-id, one of the two, with one\n" +
				"line per environment it runs in. Exit code 4 when the account has none by that\n" +
				"name, with the names it has.",
			Example: "  blcks-cli services get --name app\n" +
				"  blcks-cli services get --resource-id ph7k2m4x9q1c --format json",
		},
		Deploy: Command{
			Short: "Deploy a service into one environment",
			Long: "Deploys the service into one environment.\n" +
				"\n" +
				"The command returns as soon as the deployment is created. Run `deployments\n" +
				"get` to see the current status.\n" +
				"\n" +
				"The first deployment needs to provide a --server-type. A later deployment goes\n" +
				"onto the same server. `server-types list` prints available server types.\n" +
				"\n" +
				"Side effects: a new deployment is created, and on the first deployment a\n" +
				"server is created at the provider. Every call creates a new deployment, so it\n" +
				"is not idempotent. Exit code 4 when the service, the environment or the server\n" +
				"type is not there.",
			Example: "  blcks-cli services deploy --service-name app --environment default\n" +
				"  blcks-cli services deploy --service-name app --environment default --server-type CX23\n" +
				"  blcks-cli services deploy --service-resource-id ph7k2m4x9q1c --env-resource-id d4n8r2w6y1jf --format json",
		},
		Environments:      "environments",
		EnvironmentPrefix: "environment ",
		FlagType:          "Keep only the services of one type, such as pages or java-spring",
		FlagServerType:    "The kind of server to create, by name (only the first deployment into an environment creates one)",
	},
}
