package cli

import (
	"fmt"
	"time"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/auth"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
)

// Swapped out by tests so a stored token's expiry is predictable.
var nowFunc = time.Now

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
		Short: "Forget the stored session",
		Long: "Forgets the session for this API url. The device key is kept, so connecting\n" +
			"again after signing back in does not enrol a second device.",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			session, err := newSession(opts)
			if err != nil {
				return err
			}
			if err := session.dir.DeleteToken(session.apiURL()); err != nil {
				return err
			}
			fmt.Fprintf(cmd.ErrOrStderr(), "signed out of %s\n", session.environment.Name)
			return nil
		},
	}
}
