package cli

import (
	"context"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// domainTable is how `domains list` prints one domain.
var domainTable = output.Table[api.DomainResponse]{
	{Header: "name", Value: func(item api.DomainResponse) string { return item.Name }},
	{Header: "resource id", Value: func(item api.DomainResponse) string { return item.ResourceId }},
	{Header: "provisioner status", Value: func(item api.DomainResponse) string { return item.Status }},
	{Header: "health", Value: func(item api.DomainResponse) string { return output.Health(item.Health) }},
	{Header: "created", Value: func(item api.DomainResponse) string { return output.Time(item.Created) }},
}

// domainFields is how `domains get` prints one domain in text format.
func domainFields(item *api.DomainResponse) []output.Field {
	return []output.Field{
		{Label: "name", Value: item.Name},
		{Label: "resource id", Value: item.ResourceId},
		{Label: "id", Value: item.Id},
		{Label: "provisioner status", Value: item.Status},
		{Label: "health", Value: output.Health(item.Health)},
		{Label: "created", Value: output.Time(item.Created)},
		{Label: "updated", Value: output.TimeOr(item.Updated)},
	}
}

func newDomainsCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:   "domains",
		Short: "Read the domains of this account",
		Long: "Show the configured domains. Domains are created and verified in the console;\n" +
			"the CLI only reads them.",
		Example: "  blcks-cli domains list\n" +
			"  blcks-cli domains get --name example.com --format json",
	}
	command.AddCommand(newDomainListCommand(opts), newDomainGetCommand(opts))
	return command
}

func newDomainListCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:   "list",
		Short: "List the domains of this account",
		Long:  "Lists all domains.",
		Example: "  blcks-cli domains list\n" +
			"  blcks-cli domains list --format json",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			session, err := newSession(opts)
			if err != nil {
				return err
			}

			domains, err := listDomains(cmd.Context(), session)
			if err != nil {
				return err
			}

			return renderList(cmd, session.format, domainTable, domains, "domains")
		},
	}
}

func newDomainGetCommand(opts *options) *cobra.Command {
	want := &selector{}

	command := &cobra.Command{
		Use:   "get",
		Short: "Show one domain",
		Long: "Shows one domain, named by --name or --resource-id, one of the two. Exit code\n" +
			"4 when the account has none by that name.",
		Example: "  blcks-cli domains get --name example.com\n" +
			"  blcks-cli domains get --resource-id ph7k2m4x9q1c --format json",
		Args: cobra.NoArgs,
		RunE: func(cmd *cobra.Command, _ []string) error {
			ctx := cmd.Context()

			session, err := newSession(opts)
			if err != nil {
				return err
			}

			id, err := resolveDomainID(ctx, session, *want)
			if err != nil {
				return err
			}

			domain, httpResponse, err := session.api(ctx).DomainsControllerAPI.
				GetDomain(ctx, id).
				Execute()
			if err != nil {
				return client.Error(err, httpResponse)
			}

			return output.Entity(cmd.OutOrStdout(), session.format, domain, domainFields(domain))
		},
	}

	addSelectorFlags(command, want, "domain")
	return command
}

// listDomains answers every domain of the tenant.
func listDomains(ctx context.Context, session *session) ([]api.DomainResponse, error) {
	return listAll(func(page int32) ([]api.DomainResponse, int64, error) {
		answer, httpResponse, err := session.api(ctx).DomainsControllerAPI.
			ListDomains(ctx).
			Page(page).
			PageSize(pageSize).
			Execute()
		if err != nil {
			return nil, 0, client.Error(err, httpResponse)
		}
		return answer.Items, answer.Total, nil
	})
}

// resolveDomainID turns what a person typed into the id the API is keyed by. The name of a domain
// is the DNS name itself, so this is the usual way in.
func resolveDomainID(ctx context.Context, session *session, want selector) (string, error) {
	domains, err := listDomains(ctx, session)
	if err != nil {
		return "", err
	}

	found, err := find("domain", domains, want, func(item api.DomainResponse) identity {
		return identity{name: item.Name, resourceID: item.ResourceId}
	})
	if err != nil {
		return "", err
	}
	return found.Id, nil
}
