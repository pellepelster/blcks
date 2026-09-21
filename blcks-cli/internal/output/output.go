// Package output renders what a command answers, in the format the caller asked for.
//
// Two rules hold for every command that uses it. The content goes to stdout and nothing else
// does, so a pipe reads the answer alone. And the shape of `--format json` is the shape of the
// API response, so what a reader learns from the OpenAPI spec is what the CLI hands them.
package output

import (
	"encoding/json"
	"fmt"
	"io"
	"strings"
	"text/tabwriter"
	"time"
)

// Format is how a command renders its answer.
type Format string

const (
	// Text is columns for a list and label/value lines for one entity: what a person reads.
	Text Format = "text"

	// JSON is the API response itself: an array for a list, an object for one entity.
	JSON Format = "json"

	// Default is the format of a CLI that was told nothing.
	Default = Text
)

// Names is every format, in the order the help text lists them.
func Names() []string { return []string{string(Text), string(JSON)} }

// Parse returns the format [name] stands for. An empty name is [Default].
func Parse(name string) (Format, error) {
	switch Format(strings.ToLower(strings.TrimSpace(name))) {
	case "":
		return Default, nil
	case Text:
		return Text, nil
	case JSON:
		return JSON, nil
	}
	return "", fmt.Errorf("no format %q, use one of: %s", name, strings.Join(Names(), ", "))
}

// Column is one column of a table: its heading, and how a row fills it.
type Column[T any] struct {
	Header string
	Value  func(T) string
}

// Table is what a list command declares once: its columns, in the order they are printed.
type Table[T any] []Column[T]

// List renders the rows of a list command.
//
// In [JSON] it is always an array, an empty one included, so a caller piping into jq does not
// have to handle a tenant with nothing yet as its own case. In [Text] an empty list prints
// nothing at all, and the command says so on stderr, where a note belongs.
func List[T any](out io.Writer, format Format, table Table[T], rows []T) error {
	if format == JSON {
		if rows == nil {
			rows = []T{}
		}
		return writeJSON(out, rows)
	}

	if len(rows) == 0 {
		return nil
	}

	writer := tabwriter.NewWriter(out, 0, 0, 2, ' ', 0)

	headers := make([]string, 0, len(table))
	for _, column := range table {
		headers = append(headers, strings.ToUpper(column.Header))
	}
	if _, err := fmt.Fprintln(writer, strings.Join(headers, "\t")); err != nil {
		return err
	}

	for _, row := range rows {
		cells := make([]string, 0, len(table))
		for _, column := range table {
			cells = append(cells, column.Value(row))
		}
		if _, err := fmt.Fprintln(writer, strings.Join(cells, "\t")); err != nil {
			return err
		}
	}

	return writer.Flush()
}

// Field is one line of an entity view: its label, and its value.
type Field struct {
	Label string
	Value string
}

// Entity renders what one `get` answers.
//
// [JSON] is the API response itself rather than the fields below, so `get --format json` and
// the API agree down to the field names. [Text] is the label/value form `whoami` already
// prints, which is why the fields come separately.
func Entity(out io.Writer, format Format, entity any, fields []Field) error {
	if format == JSON {
		return writeJSON(out, entity)
	}

	width := 0
	for _, field := range fields {
		if len(field.Label) > width {
			width = len(field.Label)
		}
	}

	for _, field := range fields {
		if _, err := fmt.Fprintf(out, "%-*s  %s\n", width, field.Label, field.Value); err != nil {
			return err
		}
	}
	return nil
}

// Failure is what an error looks like in [JSON]: the message, and the exit code the process ends
// with. It goes to stderr like every other error, so stdout stays the answer alone.
type Failure struct {
	Error string `json:"error"`
	Exit  int    `json:"exit"`
}

// Error renders a failed command in [JSON]. The text form is printed by the caller, because it
// is one line and the caller owns its prefix.
func Error(errOut io.Writer, message string, exit int) error {
	return writeJSON(errOut, Failure{Error: message, Exit: exit})
}

// writeJSON prints indented json with a closing newline, so the output is a text file and a
// terminal does not run the next prompt into it.
func writeJSON(out io.Writer, value any) error {
	encoder := json.NewEncoder(out)
	encoder.SetIndent("", "  ")
	return encoder.Encode(value)
}

// TextOr renders an absent string the way the console does, as a dash.
func TextOr(value *string) string {
	if value == nil || *value == "" {
		return "-"
	}
	return *value
}

// Time renders a timestamp the way the API carries it, as RFC 3339 in UTC, so a text column
// and the json field say the same thing.
func Time(value time.Time) string { return value.UTC().Format(time.RFC3339) }

// TimeOr renders an absent timestamp as a dash.
func TimeOr(value *time.Time) string {
	if value == nil {
		return "-"
	}
	return Time(*value)
}

// Bool renders a flag as yes or no, which is what a column of them reads as.
func Bool(value bool) string {
	if value {
		return "yes"
	}
	return "no"
}

// Health renders a health value the way the console does.
//
// The console maps every value it is sent through a catalog, where `not_checked` reads "not
// checked" (a service type that takes no readings at all). The wire value carries an underscore
// that belongs to a json field and not to a column a person reads, so only that one is rewritten;
// every other value is already an English word. [JSON] is untouched, because a program reads the
// wire value there.
func Health(value string) string {
	if value == "not_checked" {
		return "not checked"
	}
	return value
}
