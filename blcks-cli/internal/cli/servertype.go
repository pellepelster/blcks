package cli

import (
	"context"
	"fmt"
	"strconv"
	"strings"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// serverTypeTable is how `server-types list` prints one server type. The memory and the disk are
// rendered as the console renders them, so the name a person reads there is the one they type.
var serverTypeTable = output.Table[api.ServerTypeResponse]{
	{Header: "name", Value: func(item api.ServerTypeResponse) string { return item.Name }},
	{Header: "provider", Value: func(item api.ServerTypeResponse) string { return item.ProviderName }},
	{Header: "provider type", Value: func(item api.ServerTypeResponse) string { return item.ProviderType }},
	{Header: "cpus", Value: func(item api.ServerTypeResponse) string { return strconv.FormatInt(int64(item.Cpus), 10) }},
	{Header: "memory", Value: func(item api.ServerTypeResponse) string { return memory(item.Memory) }},
	{Header: "disk", Value: func(item api.ServerTypeResponse) string { return disk(item) }},
}

func newServerTypesCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "server-types",
		Short: "Read the server types a deployment can be put on",
		Long: "Reads the kinds of machine this account may deploy onto. The name is what\n" +
			"`services deploy --server-type` takes, on the first rollout of a service into\n" +
			"an environment.",
		Example: "  blcks-cli server-types list\n" +
			"  blcks-cli server-types list --format json",
	}
	command.AddCommand(newServerTypeListCommand(opts))
	return command
}

func newServerTypeListCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "list",
		Short: "List the server types a deployment can be put on",
		Long: "Lists what this account may deploy onto, one row per server type, grouped by\n" +
			"nothing: the provider is a column, because a name is unique across all of them.\n\n" +
			"The name is what `services deploy --server-type` takes. In json it is an array\n" +
			"of server type objects.",
		Example: "  blcks-cli server-types list\n" +
			"  blcks-cli server-types list --format json | jq -r '.[].name'",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			session, err := newSession(opts)
			if err != nil {
				return err
			}

			serverTypes, err := listServerTypes(cmd.Context(), session)
			if err != nil {
				return err
			}

			return renderList(cmd, session.format, serverTypeTable, serverTypes, "server types")
		},
	}
}

// listServerTypes answers every server type the tenant may deploy onto. The endpoint is not paged:
// an installation offers a handful, and which of them a tenant sees is the backend's answer.
func listServerTypes(ctx context.Context, session *session) ([]api.ServerTypeResponse, error) {
	serverTypes, httpResponse, err := session.api(ctx).ServersControllerAPI.
		ListServerTypes(ctx).
		Execute()
	if err != nil {
		return nil, client.Error(err, httpResponse)
	}
	return serverTypes, nil
}

// resolveServerTypeID turns the name of a server type into the id the API is keyed by. A name that
// is not in the list names the ones that are, which is what `server-types list` prints.
func resolveServerTypeID(ctx context.Context, session *session, name string) (string, error) {
	serverTypes, err := listServerTypes(ctx, session)
	if err != nil {
		return "", err
	}

	found, err := find("server type", serverTypes, selector{name: name}, func(item api.ServerTypeResponse) identity {
		return identity{name: item.Name}
	})
	if err != nil {
		return "", err
	}
	return found.Id, nil
}

// memory renders what the API carries in megabytes as the gigabytes the console shows.
func memory(megabytes int64) string {
	return strings.TrimSuffix(fmt.Sprintf("%.1f", float64(megabytes)/1024), ".0") + " GB"
}

// disk renders the size and the kind of storage as one column, as the console pairs them.
func disk(item api.ServerTypeResponse) string {
	return fmt.Sprintf("%d GB %s", item.DiskSize, strings.ToUpper(item.DiskType))
}
