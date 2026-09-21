package output

import (
	"bytes"
	"encoding/json"
	"strings"
	"testing"
	"time"
)

type row struct {
	Name  string `json:"name"`
	Count int    `json:"count"`
}

var rowTable = Table[row]{
	{Header: "name", Value: func(item row) string { return item.Name }},
	{Header: "count", Value: func(item row) string { return strings.Repeat("x", item.Count) }},
}

func TestParse(t *testing.T) {
	for name, want := range map[string]Format{"": Default, "text": Text, "json": JSON, " JSON ": JSON} {
		got, err := Parse(name)
		if err != nil {
			t.Fatalf("Parse(%q): %v", name, err)
		}
		if got != want {
			t.Errorf("Parse(%q) = %q, want %q", name, got, want)
		}
	}

	_, err := Parse("yaml")
	if err == nil {
		t.Fatal("Parse(\"yaml\") should fail")
	}
	// The error says what is on offer, because a wrong format is nearly always a guess.
	if !strings.Contains(err.Error(), "text") || !strings.Contains(err.Error(), "json") {
		t.Errorf("the error should list the formats, got %q", err)
	}
}

func TestListTextHasAnUpperCaseHeaderAndAlignedColumns(t *testing.T) {
	var out bytes.Buffer
	if err := List(&out, Text, rowTable, []row{{Name: "a-long-name", Count: 1}, {Name: "b", Count: 2}}); err != nil {
		t.Fatal(err)
	}

	lines := strings.Split(strings.TrimRight(out.String(), "\n"), "\n")
	if len(lines) != 3 {
		t.Fatalf("want a header and two rows, got %q", out.String())
	}
	if !strings.HasPrefix(lines[0], "NAME") {
		t.Errorf("the header should be upper case, got %q", lines[0])
	}

	// Aligned means the second column starts at the same offset on every line.
	if strings.Index(lines[1], "x") != strings.Index(lines[0], "COUNT") {
		t.Errorf("the columns are not aligned:\n%s", out.String())
	}
}

func TestListTextPrintsNothingWhenThereIsNothing(t *testing.T) {
	var out bytes.Buffer
	if err := List(&out, Text, rowTable, nil); err != nil {
		t.Fatal(err)
	}
	if out.Len() != 0 {
		t.Errorf("an empty list should print nothing, got %q", out.String())
	}
}

func TestListJSONIsAlwaysAnArray(t *testing.T) {
	var out bytes.Buffer
	if err := List(&out, JSON, rowTable, nil); err != nil {
		t.Fatal(err)
	}
	if strings.TrimSpace(out.String()) != "[]" {
		t.Errorf("an empty list should be the empty array, got %q", out.String())
	}

	out.Reset()
	if err := List(&out, JSON, rowTable, []row{{Name: "a", Count: 1}}); err != nil {
		t.Fatal(err)
	}

	var decoded []row
	if err := json.Unmarshal(out.Bytes(), &decoded); err != nil {
		t.Fatalf("the output is not json: %v (%q)", err, out.String())
	}
	if len(decoded) != 1 || decoded[0].Name != "a" || decoded[0].Count != 1 {
		t.Errorf("the rows did not survive the round trip: %+v", decoded)
	}
}

func TestEntityJSONIsTheEntityItselfRatherThanTheFields(t *testing.T) {
	var out bytes.Buffer
	entity := row{Name: "a", Count: 2}

	// The fields say something else on purpose: json has to answer the entity, not the text view.
	err := Entity(&out, JSON, entity, []Field{{Label: "label", Value: "value"}})
	if err != nil {
		t.Fatal(err)
	}

	var decoded row
	if err := json.Unmarshal(out.Bytes(), &decoded); err != nil {
		t.Fatalf("the output is not json: %v (%q)", err, out.String())
	}
	if decoded != entity {
		t.Errorf("got %+v, want %+v", decoded, entity)
	}
	if strings.Contains(out.String(), "label") {
		t.Errorf("the text labels leaked into json: %q", out.String())
	}
}

func TestEntityTextAlignsTheLabels(t *testing.T) {
	var out bytes.Buffer
	// Values that no label contains, so finding one finds the value column.
	fields := []Field{{Label: "name", Value: "1"}, {Label: "resource id", Value: "2"}}

	if err := Entity(&out, Text, row{}, fields); err != nil {
		t.Fatal(err)
	}

	lines := strings.Split(strings.TrimRight(out.String(), "\n"), "\n")
	if len(lines) != 2 {
		t.Fatalf("want one line per field, got %q", out.String())
	}
	if strings.Index(lines[0], "1") != strings.Index(lines[1], "2") {
		t.Errorf("the values are not aligned:\n%s", out.String())
	}
}

func TestValuesRenderTheWayTheConsoleDoes(t *testing.T) {
	if got := TextOr(nil); got != "-" {
		t.Errorf("an absent string should be a dash, got %q", got)
	}
	if got := TimeOr(nil); got != "-" {
		t.Errorf("an absent time should be a dash, got %q", got)
	}
	if got := Bool(true); got != "yes" {
		t.Errorf("Bool(true) = %q, want yes", got)
	}

	// UTC and RFC 3339, so the column and the json field say the same thing.
	moment := time.Date(2026, 9, 15, 10, 30, 0, 0, time.FixedZone("CEST", 2*60*60))
	if got := Time(moment); got != "2026-09-15T08:30:00Z" {
		t.Errorf("Time = %q, want 2026-09-15T08:30:00Z", got)
	}
}

func TestHealthReadsAsAWordAndNotAsAWireValue(t *testing.T) {
	// the one value that carries an underscore; the console writes "not checked" too
	if got := Health("not_checked"); got != "not checked" {
		t.Errorf("Health(\"not_checked\") = %q, want \"not checked\"", got)
	}

	// every other value is already a word, and an unknown one is printed as it arrived
	for _, value := range []string{"healthy", "unhealthy", "unknown", "something-new"} {
		if got := Health(value); got != value {
			t.Errorf("Health(%q) = %q, want it unchanged", value, got)
		}
	}
}
