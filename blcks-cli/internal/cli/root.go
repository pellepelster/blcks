// Package cli is the blcks command line: what a tenant uses to reach a service that
// only listens on its own machine.
package cli

import (
	"context"
	"fmt"
	"os"
	"os/signal"
	"strings"
	"syscall"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/auth"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
	"github.com/pellepelster/blcks/blcks-cli/internal/environment"
)

// Version is the revision this binary was built from: the short commit hash, or VERSION when the
// build was given one. The dev:cli:build mise task stamps it over -ldflags; a build that does not,
// dev:cli:build:host or a plain `go build`, keeps the default below. The controller reports its own
// version the same way (/api/v1/info).
var Version = "dev"

// EnvironmentVariable names the installation to reach: prod, test or local. It is the only way to
// say so, and deliberately not a flag - `connect --environment` already means the environment a
// service runs in, and one word for two things is how somebody tunnels into the wrong place.
const EnvironmentVariable = "BLCKS_ENV"

type options struct {
	configHome string
	verbose    bool
}

// session is the state every command shares once the flags are resolved.
type session struct {
	options     *options
	dir         *config.Dir
	environment environment.Environment
}

func newSession(opts *options) (*session, error) {
	// Only from the environment, deliberately: `connect --environment` already means the
	// environment a service runs in, and one word for two things is how somebody ends up
	// tunnelling into the wrong installation.
	resolved, err := environment.Resolve(os.Getenv(EnvironmentVariable))
	if err != nil {
		return nil, err
	}

	dir := config.At(opts.configHome)
	if opts.configHome == "" {
		if dir, err = config.Default(); err != nil {
			return nil, err
		}
	}

	return &session{options: opts, dir: dir, environment: resolved}, nil
}

func (s *session) apiURL() string { return s.environment.APIURL }

func (s *session) authConfig() auth.Config {
	return auth.Config{
		Issuer:   s.environment.Issuer,
		ClientID: s.environment.ClientID,
		Scopes:   []string{"openid"},
	}
}

// tokenSource hands the stored access token to each request, refreshing it first when it
// has expired. A device that was signed in days ago therefore keeps working without the
// user being sent through the browser again.
func (s *session) tokenSource(ctx context.Context) client.TokenSource {
	return func() (string, error) {
		token, found, err := s.dir.Token(s.apiURL())
		if err != nil {
			return "", err
		}
		if !found {
			return "", fmt.Errorf("not signed in to %s, run `blcks login`", s.environment.Name)
		}
		if !token.Expired() {
			return token.AccessToken, nil
		}
		if token.RefreshToken == "" {
			return "", fmt.Errorf("the session for %s expired, run `blcks login`", s.environment.Name)
		}

		cfg := s.authConfig()
		endpoints, err := auth.Discover(ctx, cfg)
		if err != nil {
			return "", err
		}
		refreshed, err := auth.Refresh(ctx, cfg, endpoints, token.RefreshToken)
		if err != nil {
			return "", fmt.Errorf("the session for %s could not be refreshed, run `blcks login`: %w", s.environment.Name, err)
		}

		stored := config.Token{
			AccessToken:  refreshed.AccessToken,
			RefreshToken: refreshed.RefreshToken,
			Expires:      refreshed.Expiry(nowFunc()),
		}
		if stored.RefreshToken == "" {
			stored.RefreshToken = token.RefreshToken
		}
		if err := s.dir.SaveToken(s.apiURL(), stored); err != nil {
			return "", err
		}
		return stored.AccessToken, nil
	}
}

func (s *session) api(ctx context.Context) *api.APIClient {
	return client.New(s.apiURL(), s.tokenSource(ctx))
}

func newRootCommand() *cobra.Command {
	opts := &options{}

	root := &cobra.Command{
		Use:   "blcks",
		Short: "Reach a blcks service from this machine",
		Long: "blcks opens a local port that reaches a service running on its own machine,\n" +
			"through a wireguard tunnel this process runs itself. No root, and no network\n" +
			"interface on this machine.\n\n" +
			"Set " + EnvironmentVariable + " to reach an installation other than " + environment.Default +
			": " + strings.Join(environment.Names(), ", ") + ".",
		SilenceUsage:  true,
		SilenceErrors: true,
	}

	flags := root.PersistentFlags()
	flags.StringVar(&opts.configHome, "config-home", "", "Directory holding the device key and tokens (default ~/.config/blcks)")
	flags.BoolVar(&opts.verbose, "verbose", false, "Log what the tunnel is doing")

	root.AddCommand(
		newLoginCommand(opts),
		newLogoutCommand(opts),
		newWhoamiCommand(opts),
		newConnectCommand(opts),
		newVersionCommand(),
	)

	return root
}

// Execute runs the CLI and returns the process exit code.
func Execute() int {
	// Ctrl-C has to reach the connect command rather than killing the process outright:
	// it is how a forward is ended, and the tunnel wants closing on the way out.
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	if err := newRootCommand().ExecuteContext(ctx); err != nil {
		if ctx.Err() != nil {
			return 0
		}
		fmt.Fprintln(os.Stderr, "error:", err)
		return 1
	}
	return 0
}

func newVersionCommand() *cobra.Command {
	return &cobra.Command{
		Use:   "version",
		Short: "Print the version",
		Args:  cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			fmt.Fprintln(cmd.OutOrStdout(), Version)
			return nil
		},
	}
}
