package cli

import (
	"fmt"
	"strings"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// pageSize is how many entries one page of a list asks for. It is the largest the backend serves,
// so reading a whole list is one request for all but the largest tenants.
const pageSize = 200

// listAll walks every page of a paged endpoint and answers everything it holds.
//
// A list command reads the whole list rather than one page: what a caller pipes into another
// program is the answer, and a page boundary is not something the answer should have in it.
//
// readPage answers one page and how many entries the whole list has. A short page is the last one,
// and so is a full page that reaches the total. Both are checked, so a list that shrinks between
// two reads still ends the walk.
func listAll[T any](readPage func(page int32) ([]T, int64, error)) ([]T, error) {
	var all []T

	for page := int32(0); ; page++ {
		items, total, err := readPage(page)
		if err != nil {
			return nil, err
		}

		all = append(all, items...)

		if len(items) < pageSize || int64(len(all)) >= total {
			return all, nil
		}
	}
}

// selector is how a `get` names one entity. Exactly one of the two is set: the flags are declared
// mutually exclusive, and one of them required.
type selector struct {
	// name is what a person knows an entity by, and what they typed to create it.
	name string

	// resourceID is the short id an entity has outside the database. It is what a log line, a
	// machine token and a script carry, so it is the second way in.
	resourceID string
}

// String is what an error calls the selector, so the reader sees what was looked for.
func (s selector) String() string {
	if s.resourceID != "" {
		return fmt.Sprintf("resource id %q", s.resourceID)
	}
	return fmt.Sprintf("name %q", s.name)
}

// identity is the two ids one entity can be selected by.
type identity struct {
	name       string
	resourceID string
}

// find answers the one entity that [want] names.
//
// The lookup is here rather than in the backend, for the reason `connect` resolves a service name
// here: the API addresses an entity by id, and a CLI is one of the few places a human types a
// name. What was there is listed in the error, because the usual reason for a miss is a typo or a
// session on the wrong installation.
func find[T any](kind string, items []T, want selector, identify func(T) identity) (T, error) {
	var none T

	known := make([]string, 0, len(items))
	for _, item := range items {
		has := identify(item)

		if want.resourceID != "" {
			if has.resourceID == want.resourceID {
				return item, nil
			}
			known = append(known, has.resourceID)
			continue
		}

		if has.name == want.name {
			return item, nil
		}
		known = append(known, has.name)
	}

	if len(known) == 0 {
		return none, fmt.Errorf("no %s with %s, and this tenant has none", kind, want)
	}
	return none, fmt.Errorf("no %s with %s, available: %s", kind, want, strings.Join(known, ", "))
}

// addSelectorFlags declares the two ways a `get` names an entity, and that exactly one of them has
// to be given.
func addSelectorFlags(command *cobra.Command, want *selector, kind string) {
	addSelectorFlagsNamed(command, want, kind, "name", "resource-id")
}

// addSelectorFlagsNamed is [addSelectorFlags] under flag names of its own. A command that names
// two entities cannot put both on --name, so the second one says which entity it selects.
func addSelectorFlagsNamed(command *cobra.Command, want *selector, kind, nameFlag, resourceIDFlag string) {
	flags := command.Flags()
	flags.StringVar(&want.name, nameFlag, "", "The name of the "+kind)
	flags.StringVar(&want.resourceID, resourceIDFlag, "", "The resource id of the "+kind)

	command.MarkFlagsMutuallyExclusive(nameFlag, resourceIDFlag)
	command.MarkFlagsOneRequired(nameFlag, resourceIDFlag)
}

// renderList prints the rows of a list command.
//
// An empty list is a note rather than content, so in text format it is said on stderr and stdout
// stays empty. In json format it is the empty array, which [output.List] writes to stdout like any
// other answer.
func renderList[T any](cmd *cobra.Command, format output.Format, table output.Table[T], rows []T, plural string) error {
	if format == output.Text && len(rows) == 0 {
		fmt.Fprintf(cmd.ErrOrStderr(), "no %s\n", plural)
	}
	return output.List(cmd.OutOrStdout(), format, table, rows)
}
