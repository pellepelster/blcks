package ports

import (
	"strings"
	"testing"
)

var (
	postgresql = Port{Name: "postgresql", Port: 5432, Title: "PostgreSQL"}
	http       = Port{Name: "http", Port: 8080, Title: "HTTP"}
	admin      = Port{Name: "admin", Port: 9090, Title: "Admin"}
)

func TestResolve(t *testing.T) {
	t.Run("uses the only exported port when none is asked for", func(t *testing.T) {
		got, err := Resolve([]Port{postgresql}, "", "postgresql-standalone")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if got != postgresql {
			t.Fatalf("got %v, want %v", got, postgresql)
		}
	})

	t.Run("matches a port by name", func(t *testing.T) {
		got, err := Resolve([]Port{http, admin}, "admin", "java-spring")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if got != admin {
			t.Fatalf("got %v, want %v", got, admin)
		}
	})

	t.Run("matches a port by its number, which is what people type", func(t *testing.T) {
		got, err := Resolve([]Port{http, admin}, "9090", "java-spring")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if got != admin {
			t.Fatalf("got %v, want %v", got, admin)
		}
	})

	t.Run("prefers a name over a number when both could match", func(t *testing.T) {
		named := Port{Name: "8080", Port: 5432}
		numbered := Port{Name: "other", Port: 8080}

		got, err := Resolve([]Port{numbered, named}, "8080", "java-spring")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if got != named {
			t.Fatalf("got %v, want the port named 8080", got)
		}
	})

	t.Run("refuses to guess between several ports", func(t *testing.T) {
		_, err := Resolve([]Port{http, admin}, "", "java-spring")
		if err == nil {
			t.Fatal("expected an error naming the choices")
		}
		for _, want := range []string{"--port", "http (8080)", "admin (9090)"} {
			if !contains(err.Error(), want) {
				t.Fatalf("error %q does not mention %q", err, want)
			}
		}
	})

	t.Run("reports a service type that exports nothing", func(t *testing.T) {
		_, err := Resolve(nil, "", "pages")
		if err == nil {
			t.Fatal("expected an error")
		}
		if !contains(err.Error(), "pages") {
			t.Fatalf("error %q does not name the service type", err)
		}
	})

	t.Run("lists what is available when the name is unknown", func(t *testing.T) {
		_, err := Resolve([]Port{http, admin}, "postgresql", "java-spring")
		if err == nil {
			t.Fatal("expected an error")
		}
		for _, want := range []string{"postgresql", "http (8080)", "admin (9090)"} {
			if !contains(err.Error(), want) {
				t.Fatalf("error %q does not mention %q", err, want)
			}
		}
	})
}

func TestNamesIsStable(t *testing.T) {
	first := Names([]Port{http, admin, postgresql})
	second := Names([]Port{postgresql, http, admin})

	if first != second {
		t.Fatalf("the same ports read differently: %q and %q", first, second)
	}
}

func contains(haystack, needle string) bool { return strings.Contains(haystack, needle) }
