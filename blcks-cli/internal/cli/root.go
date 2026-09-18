// Package cli is blcks-cli, the blcks command line: what a tenant uses to reach a service that
// only listens on its own machine.
package cli

import (
	"context"
	"errors"
	"fmt"
	"io"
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
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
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

// The exit codes. They are the contract a script or an agent reads before the message, so each
// says what kind of thing went wrong rather than which; the message on stderr says which.
const (
	// ExitOK: the command did what it was asked, or a forward was ended with ctrl-c.
	ExitOK = 0

	// ExitFailure: the command could not do it - the backend refused, the network, a file.
	ExitFailure = 1

	// ExitUsage: the command line was wrong - an unknown command, flag or argument, a flag
	// without its pair, or a --format or BLCKS_ENV that is not one of the known values.
	ExitUsage = 2

	// ExitSignedOut: this machine has no session for the installation, or it expired.
	ExitSignedOut = 3

	// ExitNotFound: the tenant has nothing named what was asked for.
	ExitNotFound = 4
)

// usageError says the command line was wrong, so the answer is [ExitUsage]. Cobra's own
// errors - unknown command, bad flag, wrong argument count - are wrapped in it by [Execute];
// this is for what the CLI checks itself, such as the value of --format.
type usageError struct {
	err error
}

func (e *usageError) Error() string { return e.err.Error() }
func (e *usageError) Unwrap() error { return e.err }

type options struct {
	configHome string
	verbose    bool
	format     string
}

// session is the state every command shares once the flags are resolved.
type session struct {
	options     *options
	dir         *config.Dir
	environment environment.Environment
	format      output.Format
}

// resolveEnvironment is swapped out by tests, so a command can be run against a server the test
// itself holds. Nothing else may change it: which installation the CLI reaches is a deliberate
// choice, and [EnvironmentVariable] is how a person makes it.
var resolveEnvironment = environment.Resolve

func newSession(opts *options) (*session, error) {
	// Only from the environment, deliberately: `connect --environment` already means the
	// environment a service runs in, and one word for two things is how somebody ends up
	// tunnelling into the wrong installation.
	resolved, err := resolveEnvironment(os.Getenv(EnvironmentVariable))
	if err != nil {
		return nil, &usageError{err}
	}

	format, err := output.Parse(opts.format)
	if err != nil {
		return nil, &usageError{err}
	}

	dir := config.At(opts.configHome)
	if opts.configHome == "" {
		if dir, err = config.Default(); err != nil {
			return nil, err
		}
	}

	return &session{options: opts, dir: dir, environment: resolved, format: format}, nil
}

func (s *session) apiURL() string { return s.environment.APIURL }

func (s *session) authConfig() auth.Config {
	return auth.Config{
		Issuer:   s.environment.Issuer,
		ClientID: s.environment.ClientID,
		// offline_access asks for a refresh token that lives in an offline session: one
		// with lifetimes of its own, that does not end when the browser's session does.
		// Without it the CLI's sign-in would last exactly as long as the console's.
		Scopes: []string{"openid", "offline_access"},
	}
}

// tokenSource hands the stored access token to each request, refreshing it first when it
// has expired. A device that was signed in days ago therefore keeps working without the
// user being sent through the browser again, for as long as the provider's offline
// session lasts.
func (s *session) tokenSource(ctx context.Context) client.TokenSource {
	return func() (string, error) {
		token, found, err := s.dir.Token(s.apiURL())
		if err != nil {
			return "", err
		}
		if !found {
			// A [client.AuthError] rather than any error: this runs inside the bearer
			// transport, and net/http would otherwise wrap it in the request url.
			return "", &client.AuthError{
				Message: fmt.Sprintf("not logged in to %s, run `blcks-cli auth login`", s.environment.Name),
			}
		}
		if !token.Expired() {
			return token.AccessToken, nil
		}
		if token.RefreshToken == "" {
			return "", &client.AuthError{
				Message: fmt.Sprintf("the session for %s expired, run `blcks-cli auth login`", s.environment.Name),
			}
		}

		cfg := s.authConfig()
		endpoints, err := auth.Discover(ctx, cfg)
		if err != nil {
			return "", err
		}
		refreshed, err := auth.Refresh(ctx, cfg, endpoints, token.RefreshToken)
		if err != nil {
			return "", &client.AuthError{
				Message: fmt.Sprintf("the session for %s could not be refreshed, run `blcks-cli auth login`", s.environment.Name),
				Cause:   err,
			}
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

// uploader is the one call the generated client cannot make, on the same installation and
// with the same token as [session.api] - see [client.Uploader].
func (s *session) uploader(ctx context.Context) *client.Uploader {
	return client.NewUploader(s.apiURL(), s.tokenSource(ctx))
}

// newRootCommand builds the CLI. Tests run what it answers with their own streams and arguments;
// [Execute] is the same command with the process's.
func newRootCommand() *cobra.Command {
	root, _ := newRoot()
	return root
}

// newRoot builds the CLI and hands back the flags it parses into, which is how [Execute] knows
// the format an error is to be printed in once the command has failed.
func newRoot() (*cobra.Command, *options) {
	opts := &options{}

	root := &cobra.Command{
		Use:   "blcks-cli",
		Short: "Read, roll out and reach the services of a Solidblocks account",
		Long: "blcks-cli reads what an account has, rolls a service out, and opens a local port that\n" +
			"reaches a service running on its own machine, through a wireguard tunnel this\n" +
			"process runs itself. No root, and no network interface on this machine.\n\n" +
			"Every command but `auth login` and `version` needs a session: run `blcks-cli auth\n" +
			"login` once per machine and installation. `auth whoami` says whether there is one.\n" +
			"Run `blcks-cli <command> --help` for what one command does, its flags and examples.\n\n" +
			"What a command answers goes to stdout, and everything else - notes, progress,\n" +
			"warnings, errors - to stderr, so any command can be piped into another. Use\n" +
			"--format json to have a program read the answer: a list is a json array, one\n" +
			"entity is a json object in the shape of the API response, and an error is one\n" +
			"json object on stderr, {\"error\": \"<message>\", \"exit\": <code>}.\n\n" +
			"The exit code says what kind of thing went wrong:\n" +
			"  0  done, or a forward ended with ctrl-c\n" +
			"  1  failed: the backend refused, the network, a file\n" +
			"  2  usage: unknown command, flag or argument, or a bad --format or " + EnvironmentVariable + "\n" +
			"  3  not logged in, or the session expired: run `blcks-cli auth login`\n" +
			"  4  nothing named what was asked for: no such service, environment, domain,\n" +
			"     deployment or server type\n\n" +
			"Set " + EnvironmentVariable + " to reach an installation other than " + environment.Default +
			": " + strings.Join(environment.Names(), ", ") + ".\n" +
			"Sessions are kept per installation.",
		Example: "  blcks-cli auth login\n" +
			"  blcks-cli services list --format json\n" +
			"  blcks-cli services deploy --service-name app --environment default\n" +
			"  blcks-cli connect postgres-1",
		SilenceUsage:  true,
		SilenceErrors: true,
	}

	flags := root.PersistentFlags()
	flags.StringVar(&opts.configHome, "config-home", "", "Directory holding the device key and tokens (default ~/.config/blcks)")
	flags.BoolVar(&opts.verbose, "verbose", false, "Log what the tunnel is doing")
	flags.StringVar(&opts.format, "format", string(output.Default),
		"How to render what a command answers: "+strings.Join(output.Names(), " or "))

	root.AddCommand(
		newAuthCommand(opts),
		newConnectCommand(opts),
		newEnvironmentsCommand(opts),
		newServicesCommand(opts),
		newJavaSpringCommand(opts),
		newDeploymentsCommand(opts),
		newDomainsCommand(opts),
		newServerTypesCommand(opts),
		newVersionCommand(opts),
	)

	return root, opts
}

// Execute runs the CLI and returns the process exit code.
func Execute() int {
	// Ctrl-C has to reach the connect command rather than killing the process outright:
	// it is how a forward is ended, and the tunnel wants closing on the way out.
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	return execute(ctx, os.Args[1:], os.Stdout, os.Stderr)
}

// execute runs one command line on the given streams and answers the exit code, which is what
// [Execute] does with the process's own. It is the whole of the exit code contract: what ends
// on which code, and how an error is printed.
func execute(ctx context.Context, args []string, out, errOut io.Writer) int {
	root, opts := newRoot()
	root.SetArgs(args)
	root.SetOut(out)
	root.SetErr(errOut)

	// Cobra answers an unknown command, a bad flag, a wrong argument count and a flag group
	// that is not satisfied as plain errors, and all of them before any command runs. So
	// whether a command was reached is what tells a usage error from a failure. It is marked
	// in the command itself, because the flag groups are checked after every pre-run hook.
	started := false
	markStarted(root, &started)

	err := root.ExecuteContext(ctx)
	if err == nil || ctx.Err() != nil {
		return ExitOK
	}
	if !started {
		err = &usageError{err}
	}

	code := exitCode(err)
	report(errOut, opts.format, err, code)
	return code
}

// markStarted wraps every command's RunE so that [started] says whether one was reached: what
// fails before that is a usage error, and what fails after it is the command's own.
func markStarted(command *cobra.Command, started *bool) {
	if run := command.RunE; run != nil {
		command.RunE = func(cmd *cobra.Command, args []string) error {
			*started = true
			return run(cmd, args)
		}
	}
	for _, child := range command.Commands() {
		markStarted(child, started)
	}
}

// exitCode is the code an error is answered with; see the Exit constants.
func exitCode(err error) int {
	var usage *usageError
	var signedOut *client.AuthError
	var missing *notFoundError
	var refused *client.APIError

	switch {
	case errors.As(err, &usage):
		return ExitUsage
	case errors.As(err, &signedOut):
		return ExitSignedOut
	case errors.As(err, &missing):
		return ExitNotFound
	case errors.As(err, &refused) && refused.NotFound():
		return ExitNotFound
	}
	return ExitFailure
}

// report prints the error the way the caller asked to read answers.
//
// In text it is the one line a person reads. In json it is one object, so a program that
// reads stderr does not have to parse a sentence; the exit code is repeated in it because a
// program that has the object does not always have the code beside it. The format is read
// from the flag rather than from a session, because most usage errors happen before there is
// one; a format that will not parse is reported as text, which is what the error is about.
func report(errOut io.Writer, formatName string, err error, code int) {
	format, parseErr := output.Parse(formatName)
	if parseErr == nil && format == output.JSON {
		if writeErr := output.Error(errOut, err.Error(), code); writeErr == nil {
			return
		}
	}
	fmt.Fprintln(errOut, "error:", err)
}

// versionAnswer is what `version --format json` answers: the one field, named, so a program
// that reads it does not have to know that the text form is the bare string.
type versionAnswer struct {
	Version string `json:"version"`
}

func newVersionCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "version",
		Short: "Print the version of this binary",
		Long: "Prints the revision this binary was built from: a short commit hash, a release\n" +
			"version, or `dev` for a plain build. Needs no session. The controller reports\n" +
			"its own version the same way.",
		Example: "  blcks-cli version\n" +
			"  blcks-cli version --format json",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			format, err := output.Parse(opts.format)
			if err != nil {
				return &usageError{err}
			}
			if format == output.JSON {
				return output.Entity(cmd.OutOrStdout(), format, versionAnswer{Version: Version}, nil)
			}
			fmt.Fprintln(cmd.OutOrStdout(), Version)
			return nil
		},
	}
}
