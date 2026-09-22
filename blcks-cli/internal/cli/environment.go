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
	{Header: t.Common.Name, Value: func(item api.EnvironmentResponse) string { return item.Name }},
	{Header: t.Common.ResourceID, Value: func(item api.EnvironmentResponse) string { return item.ResourceId }},
	{Header: t.Common.ProvisionerStatus, Value: func(item api.EnvironmentResponse) string { return item.Status }},
	{Header: t.Common.Health, Value: func(item api.EnvironmentResponse) string { return output.Health(item.Health) }},
	{Header: t.Common.Default, Value: func(item api.EnvironmentResponse) string { return output.Bool(item.PublicDefault) }},
	{Header: t.Common.Created, Value: func(item api.EnvironmentResponse) string { return output.Time(item.Created) }},
}

// environmentFields is how `environments get` prints one environment in text format.
func environmentFields(item *api.EnvironmentResponse) []output.Field {
	return []output.Field{
		{Label: t.Common.Name, Value: item.Name},
		{Label: t.Common.ResourceID, Value: item.ResourceId},
		{Label: t.Common.ID, Value: item.Id},
		{Label: t.Common.ProvisionerStatus, Value: item.Status},
		{Label: t.Common.Health, Value: output.Health(item.Health)},
		{Label: t.Common.Default, Value: output.Bool(item.PublicDefault)},
		{Label: t.Common.Created, Value: output.Time(item.Created)},
		{Label: t.Common.DeletionRequested, Value: output.TimeOr(item.DeletionRequested)},
		{Label: t.Common.Deleted, Value: output.TimeOr(item.Deleted)},
	}
}

func newEnvironmentsCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:     "environments",
		Short:   t.Environments.Short,
		Long:    t.Environments.Long,
		Example: t.Environments.Example,
	}
	command.AddCommand(newEnvironmentListCommand(opts), newEnvironmentGetCommand(opts))
	return command
}

func newEnvironmentListCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:     "list",
		Short:   t.Environments.List.Short,
		Long:    t.Environments.List.Long,
		Example: t.Environments.List.Example,
		Args:    cobra.NoArgs,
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
		Use:     "get",
		Short:   t.Environments.Get.Short,
		Long:    t.Environments.Get.Long,
		Example: t.Environments.Get.Example,
		Args:    cobra.NoArgs,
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
