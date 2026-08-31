package cli

import (
	"fmt"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/client"
)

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
				return fmt.Errorf("not signed in to %s, run `blcks login`", session.environment.Name)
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

// value renders an absent field the way the console does, as a dash.
func value(text *string) string {
	if text == nil || *text == "" {
		return "-"
	}
	return *text
}
