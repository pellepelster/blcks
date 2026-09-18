package cli

import (
	"context"
	"fmt"
	"time"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/auth"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// Swapped out by tests so a stored token's expiry is predictable.
var nowFunc = time.Now

// newAuthCommand groups everything that acts on the stored session, so that signing in,
// signing out and reading who a machine is signed in as are found in one place.
func newAuthCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "auth",
		Short: "Sign in, sign out, and read the stored session",
		Long: "Acts on the session this machine keeps per installation, in ~/.config/blcks.\n" +
			"Every other command but `version` needs one; `login` makes it, `whoami` checks\n" +
			"it, and `logout` ends it.",
		Example: "  blcks-cli auth login\n" +
			"  blcks-cli auth whoami --format json\n" +
			"  blcks-cli auth logout",
	}
	command.AddCommand(newLoginCommand(opts), newLogoutCommand(opts), newWhoamiCommand(opts))
	return command
}

func newLoginCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "login",
		Short: "Sign in to Solidblocks",
		Long: "Signs in with the device authorization flow: blcks-cli prints a url and a code on\n" +
			"stderr, you approve it in a browser on any machine, and the session is stored\n" +
			"for this machine and this installation. Needs a person at a browser: it cannot\n" +
			"be done from a script alone, and it waits until the sign-in is approved.\n\n" +
			"It answers nothing on stdout. Exit code 0 means there is a session now.\n" +
			"Signing in again replaces the session; the device key is kept.",
		Example: "  blcks-cli auth login\n" +
			"  BLCKS_ENV=test blcks-cli auth login",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			// A sign-in produces a stored session, not an answer, so what it prints is a message
			// and goes to stderr. That also keeps the code and the url out of a pipe.
			messages := cmd.ErrOrStderr()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			authConfig := session.authConfig()
			endpoints, err := auth.Discover(ctx, authConfig)
			if err != nil {
				return err
			}

			authorization, err := auth.Authorize(ctx, authConfig, endpoints)
			if err != nil {
				return err
			}

			fmt.Fprintf(messages, "open %s\n", authorization.URL())
			if authorization.VerificationURIComplete == "" {
				fmt.Fprintf(messages, "and enter the code %s\n", authorization.UserCode)
			} else {
				// The url already carries the code, so the provider does not ask for it and
				// does not have to show it either - keycloak sends the url straight to the
				// sign-in page. The code is still printed, because it is what to type if the
				// url is opened without its query, and what identifies the request.
				fmt.Fprintf(messages, "and approve the sign-in, entering the code %s if you are asked for it\n", authorization.UserCode)
			}
			fmt.Fprintln(messages, "waiting for the sign-in to be approved...")

			token, err := auth.AwaitToken(ctx, authConfig, endpoints, authorization)
			if err != nil {
				return err
			}

			if err := session.dir.SaveToken(session.apiURL(), config.Token{
				AccessToken:  token.AccessToken,
				RefreshToken: token.RefreshToken,
				Expires:      token.Expiry(nowFunc()),
			}); err != nil {
				return err
			}

			fmt.Fprintf(messages, "signed in to %s (%s)\n", session.environment.Name, session.apiURL())
			return nil
		},
	}
}

func newLogoutCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "logout",
		Short: "End the stored session",
		Long: "Ends the session for this installation at the provider and forgets it on this\n" +
			"machine. The device key is kept, so connecting again after signing back in does\n" +
			"not enrol a second device. Sessions for other installations are not touched.\n\n" +
			"It answers nothing on stdout, and succeeds when there was no session to end.",
		Example: "  blcks-cli auth logout\n" +
			"  BLCKS_ENV=test blcks-cli auth logout",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()
			messages := cmd.ErrOrStderr()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			// The session on disk is an offline one and does not end with the browser's, so
			// it is ended at the provider first. A provider that cannot be reached does not
			// stop the sign-out: the token still goes, and the session idles out on its own.
			token, found, err := session.dir.Token(session.apiURL())
			if err != nil {
				return err
			}
			if found && token.RefreshToken != "" {
				if err := revoke(ctx, session, token.RefreshToken); err != nil {
					fmt.Fprintf(messages, "the session could not be ended at the provider and expires on its own: %v\n", err)
				}
			}

			if err := session.dir.DeleteToken(session.apiURL()); err != nil {
				return err
			}
			fmt.Fprintf(messages, "signed out of %s\n", session.environment.Name)
			return nil
		},
	}
}

// whoamiAnswer is what `auth whoami` answers. It is the CLI's own shape rather than the API's,
// because half of it is what this machine knows and the API does not: which installation, and
// where the session is kept.
type whoamiAnswer struct {
	// Environment is the installation the session is for: prod, test or local.
	Environment string `json:"environment"`

	// API is the url the CLI calls for it.
	API string `json:"api"`

	// User is the login name the session belongs to, when the backend says.
	User *string `json:"user"`

	// Tenant is the tenant the user acts for, when the backend says.
	Tenant *string `json:"tenant"`

	// Config is the directory holding the device key and the tokens.
	Config string `json:"config"`
}

func (a whoamiAnswer) fields() []output.Field {
	return []output.Field{
		{Label: "environment", Value: a.Environment},
		{Label: "api", Value: a.API},
		{Label: "user", Value: output.TextOr(a.User)},
		{Label: "account", Value: output.TextOr(a.Tenant)},
		{Label: "config", Value: a.Config},
	}
}

func newWhoamiCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "whoami",
		Short: "Show who this machine is signed in as",
		Long: "Answers the installation this session is for, the user and the account the\n" +
			"backend knows it as, and where the session is kept. It is the check that a\n" +
			"session exists before other commands are run: without one it fails with exit\n" +
			"code 3, and `blcks-cli auth login` is what makes one.",
		Example: "  blcks-cli auth whoami\n" +
			"  blcks-cli auth whoami --format json\n" +
			"  BLCKS_ENV=test blcks-cli auth whoami",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			response, httpResponse, err := session.api(ctx).WhoamiControllerAPI.Whoami(ctx).Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			if !response.Authenticated {
				return &client.AuthError{
					Message: fmt.Sprintf("not signed in to %s, run `blcks-cli auth login`", session.environment.Name),
				}
			}

			answer := whoamiAnswer{
				Environment: session.environment.Name,
				API:         session.apiURL(),
				User:        response.Username,
				Tenant:      response.Tenant,
				Config:      session.dir.Path(),
			}
			return output.Entity(cmd.OutOrStdout(), session.format, answer, answer.fields())
		},
	}
}

func revoke(ctx context.Context, session *session, refreshToken string) error {
	authConfig := session.authConfig()
	endpoints, err := auth.Discover(ctx, authConfig)
	if err != nil {
		return err
	}
	return auth.Revoke(ctx, authConfig, endpoints, refreshToken)
}
