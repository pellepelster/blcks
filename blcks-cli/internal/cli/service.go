package cli

import (
	"context"
	"fmt"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// serviceTable is how `services list` prints one service.
var serviceTable = output.Table[api.ServiceResponse]{
	{Header: t.Common.Name, Value: func(item api.ServiceResponse) string { return item.Name }},
	{Header: t.Common.ResourceID, Value: func(item api.ServiceResponse) string { return item.ResourceId }},
	{Header: t.Common.Type, Value: func(item api.ServiceResponse) string { return item.Type }},
	{Header: t.Common.ProvisionerStatus, Value: func(item api.ServiceResponse) string { return item.Status }},
	{Header: t.Common.Health, Value: func(item api.ServiceResponse) string { return output.Health(item.Health) }},
	{Header: t.Common.Created, Value: func(item api.ServiceResponse) string { return output.Time(item.Created) }},
}

// serviceFields is how `services get` prints one service in text format.
//
// The status of a service is constant, so what a reader wants is what each environment it runs in
// reports. That is one line per environment, named by the environment, the way the console shows
// it; a service that runs nowhere gets a dash.
func serviceFields(item *api.ServiceResponse) []output.Field {
	fields := []output.Field{
		{Label: t.Common.Name, Value: item.Name},
		{Label: t.Common.ResourceID, Value: item.ResourceId},
		{Label: t.Common.ID, Value: item.Id},
		{Label: t.Common.Type, Value: item.Type},
		{Label: t.Common.ProvisionerStatus, Value: item.Status},
		{Label: t.Common.Health, Value: output.Health(item.Health)},
		{Label: t.Common.Created, Value: output.Time(item.Created)},
		{Label: t.Common.Updated, Value: output.TimeOr(item.Updated)},
	}

	if len(item.EnvironmentStatus) == 0 {
		return append(fields, output.Field{Label: t.Services.Environments, Value: "-"})
	}

	for _, environment := range item.EnvironmentStatus {
		fields = append(fields, output.Field{
			Label: t.Services.EnvironmentPrefix + output.TextOr(environment.Environment.Name),
			Value: fmt.Sprintf("version %d, %s, %s", environment.Version, environment.Status, environment.Health),
		})
	}
	return fields
}

type serviceListOptions struct {
	serviceType string
}

func newServicesCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:     "services",
		Short:   t.Services.Short,
		Long:    t.Services.Long,
		Example: t.Services.Example,
	}
	command.AddCommand(newServiceListCommand(opts), newServiceGetCommand(opts), newServiceDeployCommand(opts))
	return command
}

func newServiceListCommand(opts *options) *cobra.Command {
	listOpts := &serviceListOptions{}

	command := &cobra.Command{
		Use:     "list",
		Short:   t.Services.List.Short,
		Long:    t.Services.List.Long,
		Example: t.Services.List.Example,
		Args:    cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			session, err := newSession(opts)
			if err != nil {
				return err
			}

			services, err := listServices(cmd.Context(), session, listOpts.serviceType)
			if err != nil {
				return err
			}

			return renderList(cmd, session.format, serviceTable, services, "services")
		},
	}

	command.Flags().StringVar(&listOpts.serviceType, "type", "", t.Services.FlagType)
	return command
}

func newServiceGetCommand(opts *options) *cobra.Command {
	want := &selector{}

	command := &cobra.Command{
		Use:     "get",
		Short:   t.Services.Get.Short,
		Long:    t.Services.Get.Long,
		Example: t.Services.Get.Example,
		Args:    cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			found, err := resolveService(ctx, session, *want)
			if err != nil {
				return err
			}

			// The list answers the whole service, and there is no endpoint that answers one by id,
			// so what was found is what is printed.
			return output.Entity(cmd.OutOrStdout(), session.format, found, serviceFields(&found))
		},
	}

	addSelectorFlags(command, want, "service")
	return command
}

// deployOptions is what `services deploy` was told: which service, into which environment, and on
// what kind of machine if this is the rollout that makes one.
type deployOptions struct {
	service     selector
	environment selector
	serverType  string
}

func newServiceDeployCommand(opts *options) *cobra.Command {
	deployOpts := &deployOptions{}

	command := &cobra.Command{
		Use:     "deploy",
		Short:   t.Services.Deploy.Short,
		Long:    t.Services.Deploy.Long,
		Example: t.Services.Deploy.Example,
		Args:    cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			service, err := resolveService(ctx, session, deployOpts.service)
			if err != nil {
				return err
			}

			environmentID, err := resolveEnvironmentID(ctx, session, deployOpts.environment)
			if err != nil {
				return err
			}

			request := api.CreateDeploymentRequest{Service: service.Id, Environment: environmentID}
			if deployOpts.serverType != "" {
				serverTypeID, err := resolveServerTypeID(ctx, session, deployOpts.serverType)
				if err != nil {
					return err
				}
				request.ServerType = &serverTypeID
			}

			deployment, httpResponse, err := session.api(ctx).DeploymentsControllerAPI.
				CreateDeployment(ctx).
				CreateDeploymentRequest(request).
				Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			// The deployment is the answer; that it was asked for is a note.
			fmt.Fprintf(cmd.ErrOrStderr(), "deploying %s into %s as version %d\n",
				service.Name, deployment.Environment.Name, deployment.Version)

			return output.Entity(cmd.OutOrStdout(), session.format, deployment, deploymentFields(deployment))
		},
	}

	// Both entities are named in full. A command that selects one thing calls its flags --name
	// and --resource-id; one that selects two says which is which, so neither has to be guessed
	// from the order or the command.
	addSelectorFlagsNamed(command, &deployOpts.service, "service", "service-name", "service-resource-id")
	addSelectorFlagsNamed(command, &deployOpts.environment, "environment", "environment", "env-resource-id")
	command.Flags().StringVar(&deployOpts.serverType, "server-type", "", t.Services.FlagServerType)

	return command
}

// listServices answers every service of the tenant, or only those of one type.
func listServices(ctx context.Context, session *session, serviceType string) ([]api.ServiceResponse, error) {
	return listAll(func(page int32) ([]api.ServiceResponse, int64, error) {
		request := session.api(ctx).ServicesControllerAPI.
			ListServices(ctx).
			Page(page).
			PageSize(pageSize)
		if serviceType != "" {
			request = request.Type_(serviceType)
		}

		answer, httpResponse, err := request.Execute()
		if err != nil {
			return nil, 0, client.Error(err, httpResponse)
		}
		return answer.Items, answer.Total, nil
	})
}

// resolveService turns what a person typed into the service it names.
func resolveService(ctx context.Context, session *session, want selector) (api.ServiceResponse, error) {
	services, err := listServices(ctx, session, "")
	if err != nil {
		return api.ServiceResponse{}, err
	}

	return find("service", services, want, func(item api.ServiceResponse) identity {
		return identity{name: item.Name, resourceID: item.ResourceId}
	})
}
