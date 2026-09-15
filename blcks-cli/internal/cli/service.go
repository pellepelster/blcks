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
	{Header: "name", Value: func(item api.ServiceResponse) string { return item.Name }},
	{Header: "resource id", Value: func(item api.ServiceResponse) string { return item.ResourceId }},
	{Header: "type", Value: func(item api.ServiceResponse) string { return item.Type }},
	{Header: "status", Value: func(item api.ServiceResponse) string { return item.Status }},
	{Header: "health", Value: func(item api.ServiceResponse) string { return item.Health }},
	{Header: "created", Value: func(item api.ServiceResponse) string { return output.Time(item.Created) }},
}

// serviceFields is how `services get` prints one service in text format.
//
// The status of a service is constant, so what a reader wants is what each environment it runs in
// reports. That is one line per environment, named by the environment, the way the console shows
// it; a service that runs nowhere gets a dash.
func serviceFields(item *api.ServiceResponse) []output.Field {
	fields := []output.Field{
		{Label: "name", Value: item.Name},
		{Label: "resource id", Value: item.ResourceId},
		{Label: "id", Value: item.Id},
		{Label: "type", Value: item.Type},
		{Label: "status", Value: item.Status},
		{Label: "health", Value: item.Health},
		{Label: "created", Value: output.Time(item.Created)},
		{Label: "updated", Value: output.TimeOr(item.Updated)},
	}

	if len(item.EnvironmentStatus) == 0 {
		return append(fields, output.Field{Label: "environments", Value: "-"})
	}

	for _, environment := range item.EnvironmentStatus {
		fields = append(fields, output.Field{
			Label: "environment " + output.TextOr(environment.Environment.Name),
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
		Use:   "services",
		Short: "Read the services of this tenant",
	}
	command.AddCommand(newServiceListCommand(opts), newServiceGetCommand(opts))
	return command
}

func newServiceListCommand(opts *options) *cobra.Command {
	listOpts := &serviceListOptions{}

	command := &cobra.Command{
		Use:   "list",
		Short: "List the services of this tenant",
		Args:  cobra.NoArgs,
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

	command.Flags().StringVar(&listOpts.serviceType, "type", "", "Keep only the services of one type, such as pages or java-spring")
	return command
}

func newServiceGetCommand(opts *options) *cobra.Command {
	want := &selector{}

	command := &cobra.Command{
		Use:   "get",
		Short: "Show one service",
		Args:  cobra.NoArgs,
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
