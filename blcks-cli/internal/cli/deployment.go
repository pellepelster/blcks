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

// deploymentListOptions is what `deployments list` was told to keep. Both entities are named in
// full, the way `deployments get` and `services deploy` name theirs.
type deploymentListOptions struct {
	active      bool
	service     selector
	environment selector
}

// deploymentSelector is how `deployments get` names one rollout.
//
// A deployment has no name, so there is no --name: either the resource id, or the service and the
// environment that hold one rollout between them. Without a version that is the rollout the
// service runs now, which is what a person asking about a deployment nearly always means.
//
// The service and the environment are each named in full - --service-name, --env-resource-id and
// so on - because three entities meet in this one command and a bare --name would leave a reader
// working out which of them it meant. The plain --resource-id is the deployment's own, the thing
// the command gets.
type deploymentSelector struct {
	resourceID  string
	service     selector
	environment selector
	version     int32
}

func newDeploymentsCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "deployments",
		Short: "Read the deployments of this account",
		Long: "Reads the rollouts: each is one version of one service in one environment,\n" +
			"with the status of the machine it went onto. `services deploy` makes one;\n" +
			"`deployments get` is what says whether it is running.",
		Example: "  blcks-cli deployments list --active\n" +
			"  blcks-cli deployments get --service-name app --environment default --format json",
	}
	command.AddCommand(newDeploymentListCommand(opts), newDeploymentGetCommand(opts))
	return command
}

func newDeploymentListCommand(opts *options) *cobra.Command {
	listOpts := &deploymentListOptions{}

	command := &cobra.Command{
		Use:   "list",
		Short: "List the deployments of this account",
		Long: "Lists every rollout, newest first: the history, superseded rollouts included.\n" +
			"Pass --active to keep only what each service runs now, and --service-name or\n" +
			"--environment (or their --*-resource-id forms) to keep one service or one\n" +
			"environment. In json it is an array of deployment objects, empty when nothing\n" +
			"matches.",
		Example: "  blcks-cli deployments list\n" +
			"  blcks-cli deployments list --active --service-name app\n" +
			"  blcks-cli deployments list --environment default --format json | jq -r '.[] | .resourceId'",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			var serviceID string
			if !listOpts.service.empty() {
				service, err := resolveService(ctx, session, listOpts.service)
				if err != nil {
					return err
				}
				serviceID = service.Id
			}

			deployments, err := listDeployments(ctx, session, listOpts.active, serviceID)
			if err != nil {
				return err
			}

			if !listOpts.environment.empty() {
				environmentID, err := resolveEnvironmentID(ctx, session, listOpts.environment)
				if err != nil {
					return err
				}
				deployments = keepEnvironment(deployments, environmentID)
			}

			return renderList(cmd, session.format, deploymentTable, deployments, "deployments")
		},
	}

	command.Flags().BoolVar(&listOpts.active, "active", false, "Keep only what each service runs now")
	declareSelectorFlags(command, &listOpts.service, "service", "service-name", "service-resource-id",
		"Keep only the rollouts of the service with this name",
		"Keep only the rollouts of the service with this resource id")
	declareSelectorFlags(command, &listOpts.environment, "environment", "environment", "env-resource-id",
		"Keep only the rollouts into the environment with this name",
		"Keep only the rollouts into the environment with this resource id")

	return command
}

func newDeploymentGetCommand(opts *options) *cobra.Command {
	want := &deploymentSelector{}

	command := &cobra.Command{
		Use:   "get",
		Short: "Show one deployment",
		Long: "Shows one rollout. A deployment has no name, so it is named either by its resource\n" +
			"id, or by the service and the environment that hold it. Without --version that is\n" +
			"the rollout the service runs now.\n\n" +
			"The status and health fields say whether the rollout is running; after a\n" +
			"`services deploy`, poll this until they do. Exit code 4 when there is no such\n" +
			"deployment, service, environment or version.",
		Example: "  blcks-cli deployments get --service-name app --environment default\n" +
			"  blcks-cli deployments get --service-name app --environment default --version 3\n" +
			"  blcks-cli deployments get --resource-id d4n8r2w6y1jf --format json | jq -r .status",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			// A rollout is one service in one environment, so half the pair selects nothing.
			// Cobra can require two flags together but not two pairs, so this is said here.
			if want.resourceID == "" && want.environment.empty() {
				return fmt.Errorf("naming the service needs the environment too, by --environment or --env-resource-id")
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
	flags.Int32Var(&want.version, "version", 0, "Which rollout of that service into that environment (default the one running now)")
	declareSelectorFlags(command, &want.service, "service", "service-name", "service-resource-id")
	declareSelectorFlags(command, &want.environment, "environment", "environment", "env-resource-id")

	// Either the deployment's own resource id, or the pair that holds it; never a mix of the two.
	for _, flag := range []string{"service-name", "service-resource-id", "environment", "env-resource-id", "version"} {
		command.MarkFlagsMutuallyExclusive("resource-id", flag)
	}
	command.MarkFlagsOneRequired("resource-id", "service-name", "service-resource-id")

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

// keepEnvironment narrows a list to one environment, by the id it was resolved to rather than by
// the name that was typed - so a rollout is kept whichever way its environment was named. The
// endpoint has no environment parameter, so this happens here; every page is read first, so the
// result is the whole list either way.
func keepEnvironment(deployments []api.DeploymentResponse, environmentID string) []api.DeploymentResponse {
	kept := make([]api.DeploymentResponse, 0, len(deployments))
	for _, deployment := range deployments {
		if deployment.Environment.Id == environmentID {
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

	service, err := resolveService(ctx, session, want.service)
	if err != nil {
		return "", err
	}

	environmentID, err := resolveEnvironmentID(ctx, session, want.environment)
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
		if deployment.Environment.Id != environmentID {
			continue
		}
		if want.version != 0 && deployment.Version != want.version {
			continue
		}
		return deployment.Id, nil
	}

	// Named by what was typed rather than by the ids they were resolved to, so the reader sees
	// what they asked for.
	if want.version != 0 {
		return "", notFound("service %q has no version %d in the environment with %s",
			service.Name, want.version, want.environment)
	}
	return "", notFound("service %q runs nothing in the environment with %s", service.Name, want.environment)
}
