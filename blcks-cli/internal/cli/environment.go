package cli

import (
	"context"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// environmentTable is how `environments list` prints one environment.
var environmentTable = output.Table[api.EnvironmentResponse]{
	{Header: "name", Value: func(item api.EnvironmentResponse) string { return item.Name }},
	{Header: "resource id", Value: func(item api.EnvironmentResponse) string { return item.ResourceId }},
	{Header: "status", Value: func(item api.EnvironmentResponse) string { return item.Status }},
	{Header: "health", Value: func(item api.EnvironmentResponse) string { return item.Health }},
	{Header: "default", Value: func(item api.EnvironmentResponse) string { return output.Bool(item.PublicDefault) }},
	{Header: "created", Value: func(item api.EnvironmentResponse) string { return output.Time(item.Created) }},
}

// environmentFields is how `environments get` prints one environment in text format.
func environmentFields(item *api.EnvironmentResponse) []output.Field {
	return []output.Field{
		{Label: "name", Value: item.Name},
		{Label: "resource id", Value: item.ResourceId},
		{Label: "id", Value: item.Id},
		{Label: "status", Value: item.Status},
		{Label: "health", Value: item.Health},
		{Label: "default", Value: output.Bool(item.PublicDefault)},
		{Label: "created", Value: output.Time(item.Created)},
		{Label: "deletion requested", Value: output.TimeOr(item.DeletionRequested)},
		{Label: "deleted", Value: output.TimeOr(item.Deleted)},
	}
}

func newEnvironmentsCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "environments",
		Short: "Read the environments of this account",
		Long: "Reads the environments a service can be rolled out into. An environment is\n" +
			"named to other commands by its name (--environment) or its resource id\n" +
			"(--env-resource-id), both of which `list` prints.",
		Example: "  blcks-cli environments list\n" +
			"  blcks-cli environments get --name default --format json",
	}
	command.AddCommand(newEnvironmentListCommand(opts), newEnvironmentGetCommand(opts))
	return command
}

func newEnvironmentListCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "list",
		Short: "List the environments of this account",
		Long: "Lists every environment of the account, one row each, with its resource id,\n" +
			"status and health. In json it is an array of environment objects, empty when\n" +
			"there are none.",
		Example: "  blcks-cli environments list\n" +
			"  blcks-cli environments list --format json | jq -r '.[].name'",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			session, err := newSession(opts)
			if err != nil {
				return err
			}

			environments, err := listEnvironments(cmd.Context(), session)
			if err != nil {
				return err
			}

			return renderList(cmd, session.format, environmentTable, environments, "environments")
		},
	}
}

func newEnvironmentGetCommand(opts *options) *cobra.Command {
	want := &selector{}

	command := &cobra.Command{
		Use:   "get",
		Short: "Show one environment",
		Long: "Shows one environment, named by --name or --resource-id, one of the two.\n" +
			"Exit code 4 when the account has none by that name, with the names it has.",
		Example: "  blcks-cli environments get --name default\n" +
			"  blcks-cli environments get --resource-id d4n8r2w6y1jf --format json",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			id, err := resolveEnvironmentID(ctx, session, *want)
			if err != nil {
				return err
			}

			environment, httpResponse, err := session.api(ctx).EnvironmentsControllerAPI.
				GetEnvironment(ctx, id).
				Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			return output.Entity(cmd.OutOrStdout(), session.format, environment, environmentFields(environment))
		},
	}

	addSelectorFlags(command, want, "environment")
	return command
}

// listEnvironments answers every environment of the tenant. The endpoint is not paged, because a
// tenant has few environments and the installation caps how many.
func listEnvironments(ctx context.Context, session *session) ([]api.EnvironmentResponse, error) {
	environments, httpResponse, err := session.api(ctx).EnvironmentsControllerAPI.
		ListEnvironments(ctx).
		Execute()
	if err != nil {
		return nil, client.Error(err, httpResponse)
	}
	return environments, nil
}

// resolveEnvironmentID turns what a person typed into the id the API is keyed by.
func resolveEnvironmentID(ctx context.Context, session *session, want selector) (string, error) {
	environments, err := listEnvironments(ctx, session)
	if err != nil {
		return "", err
	}

	found, err := find("environment", environments, want, func(item api.EnvironmentResponse) identity {
		return identity{name: item.Name, resourceID: item.ResourceId}
	})
	if err != nil {
		return "", err
	}
	return found.Id, nil
}
