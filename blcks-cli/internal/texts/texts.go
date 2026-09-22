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
	Verified          string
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
	List   Command
	Get    Command
	Verify Command
	// The label of one record `verify` prints, which takes the record type.
	Record string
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
		Verified:          "verified",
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
			Short: "Show, deploy and connect to the services of a Solidblocks account",
			Long: "blcks-cli lets you work with Solidblocks managed services.\n" +
				"\n" +
				"Run `blcks-cli <command> --help` for what one command does, its flags and\n" +
				"examples.\n" +
				"\n" +
				"What a command answers goes to stdout, and everything else to stderr, so any\n" +
				"command can be piped into another. The exit code says what kind of thing went\n" +
				"wrong:\n" +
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
			Short: "Print the blcks-cli version",
			Long:  "Print the blcks-cli version",
			Example: "  blcks-cli version\n" +
				"  blcks-cli version --format json",
		},
		FlagConfigHome: "Directory holding the authentication and connect credentials (default ~/.config/blcks)",
		FlagVerbose:    "Enable verbose logging",
		FlagFormat:     "How to render retrieved data: %s",
	},
	Auth: Auth{
		Command: Command{
			Short: "Authenticate blcks-cli to a Solidblocks instance.",
			Long:  "Authenticate blcks-cli to a Solidblocks instance.",
			Example: "  blcks-cli auth login\n" +
				"  blcks-cli auth whoami --format json\n" +
				"  blcks-cli auth logout",
		},
		Login: Command{
			Short: "Log in to Solidblocks",
			Long: "Authenticate blcks-cli to a Solidblocks instance. It answers nothing on\n" +
				"stdout. Exit code 0 means there is a session now. Logging in again replaces\n" +
				"the session; the connect credentials are kept.",
			Example: "  blcks-cli auth login\n" +
				"  BLCKS_ENV=test blcks-cli auth login",
		},
		Logout: Command{
			Short: "End the current session",
			Long: "Ends the current session. The connect credentials are kept, so connecting\n" +
				"again after logging back in does not enroll a second device.\n" +
				"\n" +
				"It answers nothing on stdout, and succeeds when there was no session to end.",
			Example: "  blcks-cli auth logout\n" +
				"  BLCKS_ENV=test blcks-cli auth logout",
		},
		Whoami: Command{
			Short: "Show current login information",
			Long: "Show current login information. If no session exists it fails with exit code\n" +
				"3.",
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
			Short: "Forward a local port to a service port",
			Long: "Forwards a local port to a managed service. <service> is the name of the\n" +
				"service, as `services list` prints it. Tunnel can be canceled with ctrl-c, and\n" +
				"then exits 0 On the first run connection credentials are created in the\n" +
				"configuration directory, and deployed to the server of the service.\n" +
				"\n" +
				"When free the service's port number is chosen or a random one if already\n" +
				"taken, the parameter --local-port sets it to a specific port. --environment is\n" +
				"needed only when the service runs in more than one, and --port only when the\n" +
				"service exports more than one.",
			Example: "  blcks-cli connect postgres-1\n" +
				"  blcks-cli connect postgres-1 --local-port 15432\n" +
				"  blcks-cli connect app --environment staging --port metrics\n" +
				"  blcks-cli connect postgres-1 &  # then psql -h 127.0.0.1 -p 5432",
		},
		FlagEnvironment: "Environment the service runs in (only needed when it runs in more than one)",
		FlagPort:        "Which exported port to forward, by name (only needed when the service exports more than one)",
		FlagLocalPort:   "Local port to listen on (default the service's own port, else a free one)",
		FlagLocalHost:   "Local address to listen on",
		FlagDeviceName:  "How this machine is named in the device list (default <user>-<hostname>)",
	},
	Deployments: Deployments{
		Command: Command{
			Short: "Shows the deployments of this account",
			Long:  "Shows the deployments of this account.",
			Example: "  blcks-cli deployments list --active\n" +
				"  blcks-cli deployments get --service-name app --environment default --format json",
		},
		List: Command{
			Short: "List the deployments of this account",
			Long: "Lists every deployment. Pass --active to show only the currently active\n" +
				"deployments, and --service-name or --environment (or their --*-resource-id\n" +
				"forms) to filter on service or on environment.",
			Example: "  blcks-cli deployments list\n" +
				"  blcks-cli deployments list --active --service-name app\n" +
				"  blcks-cli deployments list --environment default --format json | jq -r '.[] | .resourceId'",
		},
		Get: Command{
			Short: "Show one deployment",
			Long: "Show one deployment. A deployment has no name, so it is referenced either by\n" +
				"its resource id, or by the service and the environment that holds it.",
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
		FlagVersion:           "Filter by deployed version, defaults to latest if not provided",
	},
	Domains: Domains{
		Command: Command{
			Short: "List the domains for this account",
			Long:  "List the configured domains.",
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
		Verify: Command{
			Short: "Verify one domain",
			Long: "Looks the verification record of one domain up, named by --name or --resource-id.\n" +
				"The domain is verified once the TXT record carries its token; until then it is\n" +
				"pending and cannot be connected to a page. Prints the records the domain needs\n" +
				"and where each stands.",
			Example: "  blcks-cli domains verify --name example.com\n" +
				"  blcks-cli domains verify --resource-id ph7k2m4x9q1c --format json",
		},
		Record: "%s record",
	},
	Environments: Environments{
		Command: Command{
			Short: "List the environments of this account",
			Long:  "List the environments of this account",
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
			Short: "Manage java-spring services of this account",
			Long: "Manage java-spring services. `services list --type java-spring` says which\n" +
				"those are.",
			Example: "  blcks-cli java-spring upload-artifact build/libs/app.jar --name app",
		},
		UploadArtifact: Command{
			Short: "Upload a new application archive to a java-spring service",
			Long: "Uploads a jar or a distribution to the java-spring service.\n" +
				"\n" +
				"A deployment already rolled out keeps the current archive until it is deployed\n" +
				"again with `services deploy`.\n" +
				"\n" +
				"Exit code 1 when the service is not of type java-spring or the file cannot be\n" +
				"read, 4 when the account has no service by that name.",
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
			Short: "List the server types a service can be deployed to",
			Long: "List the server types this account may deploy onto. The name is what `services\n" +
				"deploy --server-type` takes, on the first deployment of a service into an\n" +
				"environment.",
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
			Short: "List and deploy services",
			Long:  "List the services of the account and deploys one into an environment.",
			Example: "  blcks-cli services list --type java-spring\n" +
				"  blcks-cli services get --name app --format json\n" +
				"  blcks-cli services deploy --service-name app --environment default",
		},
		List: Command{
			Short: "Lists the services of this account",
			Long:  "Lists the services of this account",
			Example: "  blcks-cli services list\n" +
				"  blcks-cli services list --type pages\n" +
				"  blcks-cli services list --format json | jq -r '.[] | select(.health != \"healthy\") | .name'",
		},
		Get: Command{
			Short: "Shows one service",
			Long: "Shows one service, named by --name or --resource-id, one of the two. Exit\n" +
				"code 4 when the account has none by that name.",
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
				"Exit code 4 when the service, the environment or the server type is not there.",
			Example: "  blcks-cli services deploy --service-name app --environment default\n" +
				"  blcks-cli services deploy --service-name app --environment default --server-type CX23\n" +
				"  blcks-cli services deploy --service-resource-id ph7k2m4x9q1c --env-resource-id d4n8r2w6y1jf --format json",
		},
		Environments:      "environments",
		EnvironmentPrefix: "environment ",
		FlagType:          "Show only the services of one type.",
		FlagServerType:    "The type of server to create, by name (only the first deployment into an environment creates one)",
	},
}
