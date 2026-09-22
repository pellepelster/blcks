package texts

import (
	"reflect"
	"strings"
	"testing"
)

// empties names every string in [value] that was left empty, by the path it sits at.
func empties(value reflect.Value, path string, into *[]string) {
	switch value.Kind() {
	case reflect.String:
		if strings.TrimSpace(value.String()) == "" {
			*into = append(*into, path)
		}
	case reflect.Struct:
		for index := range value.NumField() {
			name := value.Type().Field(index).Name
			at := name
			if path != "" {
				at = path + "." + name
			}
			empties(value.Field(index), at, into)
		}
	}
}

// A second language would be a second [Texts] value, and go fills a field left out of a struct
// literal with the empty string rather than refusing it. This is what refuses it instead.
func TestEveryTextIsWritten(t *testing.T) {
	for name, catalog := range map[string]Texts{"EN": EN} {
		var missing []string
		empties(reflect.ValueOf(catalog), "", &missing)
		if len(missing) > 0 {
			t.Errorf("%s has %d text(s) left empty:\n  %s", name, len(missing), strings.Join(missing, "\n  "))
		}
	}
}

// A trailing space reaches a reader, and nothing in a terminal shows it. The example of a command
// is indented on purpose, so only the end of a text is checked and not its start.
func TestNoTextEndsInWhitespace(t *testing.T) {
	var all []string
	collect(reflect.ValueOf(EN), "", &all)

	for _, entry := range all {
		path, text, _ := strings.Cut(entry, "\x00")
		// a prefix, whose trailing space is what joins it to the name that follows
		if path == "Services.EnvironmentPrefix" {
			continue
		}
		if text != strings.TrimRight(text, " \t") {
			t.Errorf("%s ends in whitespace: %q", path, text)
		}
	}
}

func collect(value reflect.Value, path string, into *[]string) {
	switch value.Kind() {
	case reflect.String:
		*into = append(*into, path+"\x00"+value.String())
	case reflect.Struct:
		for index := range value.NumField() {
			name := value.Type().Field(index).Name
			at := name
			if path != "" {
				at = path + "." + name
			}
			collect(value.Field(index), at, into)
		}
	}
}
