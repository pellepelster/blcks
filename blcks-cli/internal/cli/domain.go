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
	{Header: t.Common.Name, Value: func(item api.DomainResponse) string { return item.Name }},
	{Header: t.Common.ResourceID, Value: func(item api.DomainResponse) string { return item.ResourceId }},
	{Header: t.Common.ProvisionerStatus, Value: func(item api.DomainResponse) string { return item.Status }},
	{Header: t.Common.Health, Value: func(item api.DomainResponse) string { return output.Health(item.Health) }},
	{Header: t.Common.Created, Value: func(item api.DomainResponse) string { return output.Time(item.Created) }},
}

// domainFields is how `domains get` prints one domain in text format.
func domainFields(item *api.DomainResponse) []output.Field {
	return []output.Field{
		{Label: t.Common.Name, Value: item.Name},
		{Label: t.Common.ResourceID, Value: item.ResourceId},
		{Label: t.Common.ID, Value: item.Id},
		{Label: t.Common.ProvisionerStatus, Value: item.Status},
		{Label: t.Common.Health, Value: output.Health(item.Health)},
		{Label: t.Common.Created, Value: output.Time(item.Created)},
		{Label: t.Common.Updated, Value: output.TimeOr(item.Updated)},
	}
}

func newDomainsCommand(opts *options) *cobra.Command {
	command := &cobra.Command{
		Use:     "domains",
		Short:   t.Domains.Short,
		Long:    t.Domains.Long,
		Example: t.Domains.Example,
	}
	command.AddCommand(newDomainListCommand(opts), newDomainGetCommand(opts))
	return command
}

func newDomainListCommand(opts *options) *cobra.Command {
	return &cobra.Command{
		Use:     "list",
		Short:   t.Domains.List.Short,
		Long:    t.Domains.List.Long,
		Example: t.Domains.List.Example,
		Args:    cobra.NoArgs,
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
		Use:     "get",
		Short:   t.Domains.Get.Short,
		Long:    t.Domains.Get.Long,
		Example: t.Domains.Get.Example,
		Args:    cobra.NoArgs,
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
