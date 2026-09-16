package cli

import (
	"context"
	"fmt"
	"time"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/auth"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
)

// Swapped out by tests so a stored token's expiry is predictable.
var nowFunc = time.Now

// newAuthCommand groups everything that acts on the stored session, so that signing in,
// signing out and reading who a machine is signed in as are found in one place.
func newAuthCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "auth",
		Short: "Sign in, sign out, and read the stored session",
	}
	command.AddCommand(newLoginCommand(opts), newLogoutCommand(opts), newWhoamiCommand(opts))
	return command
}

func newLoginCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "login",
		Short: "Sign in to blcks",
		Long: "Signs in with the device authorization flow: blcks prints a url and a code,\n" +
			"you approve it in a browser, and the session is stored for this machine.",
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
		Long: "Ends the session for this API url at the provider and forgets it on this machine.\n" +
			"The device key is kept, so connecting again after signing back in does not enrol\n" +
			"a second device.",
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

func newWhoamiCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "whoami",
		Short: "Show who this machine is signed in as",
		Args:  cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()
			out := cmd.OutOrStdout()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			response, httpResponse, err := session.api(ctx).WhoamiControllerAPI.Whoami(ctx).Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			if !response.Authenticated {
				return fmt.Errorf("not signed in to %s, run `blcks auth login`", session.environment.Name)
			}

			fmt.Fprintf(out, "%-12s %s\n", "environment", session.environment.Name)
			fmt.Fprintf(out, "%-12s %s\n", "api", session.apiURL())
			fmt.Fprintf(out, "%-12s %s\n", "user", value(response.Username))
			fmt.Fprintf(out, "%-12s %s\n", "tenant", value(response.Tenant))
			fmt.Fprintf(out, "%-12s %s\n", "config", session.dir.Path())
			return nil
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

// value renders an absent field the way the console does, as a dash.
func value(text *string) string {
	if text == nil || *text == "" {
		return "-"
	}
	return *text
}
