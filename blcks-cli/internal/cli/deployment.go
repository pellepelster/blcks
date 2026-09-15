package cli

import (
	"context"
	"fmt"
	"strconv"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// deploymentTable is how `deployments list` prints one deployment.
//
// A deployment has no name: it is one rollout of one service into one environment, so what names
// it to a person is that triple, and what names it to a machine is its resource id. Both are
// columns, and the resource id comes first because it is what the other commands take.
var deploymentTable = output.Table[api.DeploymentResponse]{
	{Header: "resource id", Value: func(item api.DeploymentResponse) string { return item.ResourceId }},
	{Header: "service", Value: func(item api.DeploymentResponse) string { return item.Service.Name }},
	{Header: "environment", Value: func(item api.DeploymentResponse) string { return item.Environment.Name }},
	{Header: "version", Value: func(item api.DeploymentResponse) string { return strconv.Itoa(int(item.Version)) }},
	{Header: "status", Value: func(item api.DeploymentResponse) string { return item.Status }},
	{Header: "health", Value: func(item api.DeploymentResponse) string { return item.Health }},
	{Header: "server", Value: deploymentServer},
	{Header: "created", Value: func(item api.DeploymentResponse) string { return output.Time(item.Created) }},
}

// deploymentFields is how `deployments get` prints one deployment in text format.
func deploymentFields(item *api.DeploymentResponse) []output.Field {
	return []output.Field{
		{Label: "resource id", Value: item.ResourceId},
		{Label: "id", Value: item.Id},
		{Label: "service", Value: item.Service.Name},
		{Label: "service type", Value: item.Service.Type},
		{Label: "environment", Value: item.Environment.Name},
		{Label: "version", Value: strconv.Itoa(int(item.Version))},
		{Label: "status", Value: item.Status},
		{Label: "health", Value: item.Health},
		{Label: "server", Value: deploymentServer(*item)},
		{Label: "created", Value: output.Time(item.Created)},
		{Label: "superseded by", Value: output.TextOr(item.SupersededBy)},
		{Label: "deletion requested", Value: output.TimeOr(item.DeletionRequested)},
		{Label: "deleted", Value: output.TimeOr(item.Deleted)},
	}
}

// deploymentServer is the machine the rollout reached. A deployment that has not reached one yet
// has none, which is a dash rather than an empty column.
func deploymentServer(item api.DeploymentResponse) string {
	if item.Server == nil {
		return "-"
	}
	return item.Server.Name
}

type deploymentListOptions struct {
	active      bool
	service     string
	environment string
}

// deploymentSelector is how `deployments get` names one rollout.
//
// A deployment has no name, so there is no --name: either the resource id, or the service and the
// environment that hold one rollout between them. Without a version that is the rollout the
// service runs now, which is what a person asking about a deployment nearly always means.
type deploymentSelector struct {
	resourceID  string
	service     string
	environment string
	version     int32
}

func newDeploymentsCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "deployments",
		Short: "Read the deployments of this tenant",
	}
	command.AddCommand(newDeploymentListCommand(opts), newDeploymentGetCommand(opts))
	return command
}

func newDeploymentListCommand(opts *options) *cobra.Command {
	listOpts := &deploymentListOptions{}

	command := &cobra.Command{
		Use:   "list",
		Short: "List the deployments of this tenant",
		Long: "Lists every rollout, newest first: the history, superseded rollouts included.\n" +
			"Pass --active to keep only what each service runs now.",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			var serviceID string
			if listOpts.service != "" {
				service, err := resolveService(ctx, session, selector{name: listOpts.service})
				if err != nil {
					return err
				}
				serviceID = service.Id
			}

			deployments, err := listDeployments(ctx, session, listOpts.active, serviceID)
			if err != nil {
				return err
			}

			if listOpts.environment != "" {
				deployments = keepEnvironment(deployments, listOpts.environment)
			}

			return renderList(cmd, session.format, deploymentTable, deployments, "deployments")
		},
	}

	flags := command.Flags()
	flags.BoolVar(&listOpts.active, "active", false, "Keep only what each service runs now")
	flags.StringVar(&listOpts.service, "service", "", "Keep only the rollouts of one service, by name")
	flags.StringVarP(&listOpts.environment, "environment", "e", "", "Keep only the rollouts into one environment, by name")

	return command
}

func newDeploymentGetCommand(opts *options) *cobra.Command {
	want := &deploymentSelector{}

	command := &cobra.Command{
		Use:   "get",
		Short: "Show one deployment",
		Long: "Shows one rollout. A deployment has no name, so it is named either by its resource\n" +
			"id, or by the service and the environment that hold it. Without --version that is\n" +
			"the rollout the service runs now.",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			id, err := resolveDeploymentID(ctx, session, *want)
			if err != nil {
				return err
			}

			deployment, httpResponse, err := session.api(ctx).DeploymentsControllerAPI.
				GetDeployment(ctx, id).
				Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			return output.Entity(cmd.OutOrStdout(), session.format, deployment, deploymentFields(deployment))
		},
	}

	flags := command.Flags()
	flags.StringVar(&want.resourceID, "resource-id", "", "The resource id of the deployment")
	flags.StringVar(&want.service, "service", "", "The service the rollout belongs to, by name")
	flags.StringVarP(&want.environment, "environment", "e", "", "The environment the rollout went into, by name")
	flags.Int32Var(&want.version, "version", 0, "Which rollout of that service into that environment (default the one running now)")

	// Either the resource id, or the service and the environment together; never a mix of the two.
	command.MarkFlagsMutuallyExclusive("resource-id", "service")
	command.MarkFlagsMutuallyExclusive("resource-id", "environment")
	command.MarkFlagsMutuallyExclusive("resource-id", "version")
	command.MarkFlagsOneRequired("resource-id", "service")
	command.MarkFlagsRequiredTogether("service", "environment")

	return command
}

// listDeployments answers the tenant's deployments, newest first.
//
// activeOnly keeps what each service runs now, and serviceID narrows the walk to one service in
// the query rather than in the reader. An empty serviceID asks for every service.
func listDeployments(ctx context.Context, session *session, activeOnly bool, serviceID string) ([]api.DeploymentResponse, error) {
	return listAll(func(page int32) ([]api.DeploymentResponse, int64, error) {
		request := session.api(ctx).DeploymentsControllerAPI.
			ListDeployments(ctx).
			Page(page).
			PageSize(pageSize)
		if activeOnly {
			request = request.Active(true)
		}
		if serviceID != "" {
			request = request.Service(serviceID)
		}

		answer, httpResponse, err := request.Execute()
		if err != nil {
			return nil, 0, client.Error(err, httpResponse)
		}
		return answer.Items, answer.Total, nil
	})
}

// keepEnvironment narrows a list to one environment. The endpoint has no environment parameter, so
// this happens here; every page is read first, so the result is the whole list either way.
func keepEnvironment(deployments []api.DeploymentResponse, environment string) []api.DeploymentResponse {
	kept := make([]api.DeploymentResponse, 0, len(deployments))
	for _, deployment := range deployments {
		if deployment.Environment.Name == environment {
			kept = append(kept, deployment)
		}
	}
	return kept
}

// resolveDeploymentID turns what a person typed into the id the API is keyed by.
func resolveDeploymentID(ctx context.Context, session *session, want deploymentSelector) (string, error) {
	if want.resourceID != "" {
		// The whole history, not only what runs now: a resource id in a log line is often a
		// rollout that something newer has since replaced.
		deployments, err := listDeployments(ctx, session, false, "")
		if err != nil {
			return "", err
		}

		found, err := find("deployment", deployments, selector{resourceID: want.resourceID},
			func(item api.DeploymentResponse) identity {
				return identity{resourceID: item.ResourceId}
			})
		if err != nil {
			return "", err
		}
		return found.Id, nil
	}

	service, err := resolveService(ctx, session, selector{name: want.service})
	if err != nil {
		return "", err
	}

	// Without a version the rollout that runs now is the one asked for, and the backend already
	// knows which that is; with one, the history has to be read to find it.
	deployments, err := listDeployments(ctx, session, want.version == 0, service.Id)
	if err != nil {
		return "", err
	}

	for _, deployment := range deployments {
		if deployment.Environment.Name != want.environment {
			continue
		}
		if want.version != 0 && deployment.Version != want.version {
			continue
		}
		return deployment.Id, nil
	}

	if want.version != 0 {
		return "", fmt.Errorf("service %q has no version %d in environment %q",
			want.service, want.version, want.environment)
	}
	return "", fmt.Errorf("service %q runs nothing in environment %q", want.service, want.environment)
}
