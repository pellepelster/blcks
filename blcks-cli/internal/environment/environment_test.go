package environment_test

import (
	"strings"
	"testing"

	"github.com/pellepelster/blcks/blcks-cli/internal/environment"
)

func TestResolve(t *testing.T) {
	t.Run("nothing said means the installation a person's services run in", func(t *testing.T) {
		resolved, err := environment.Resolve("")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if resolved.Name != environment.Prod {
			t.Fatalf("the default is %q, want %q", resolved.Name, environment.Prod)
		}
		if resolved.APIURL != "https://api.blcks.de" {
			t.Fatalf("the default api is %q", resolved.APIURL)
		}
		if resolved.Issuer != "https://idp.blcks.de/realms/blcks" {
			t.Fatalf("the default issuer is %q", resolved.Issuer)
		}
	})

	t.Run("test is the blcks-test.de installation", func(t *testing.T) {
		resolved, err := environment.Resolve("test")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if resolved.APIURL != "https://api.blcks-test.de" {
			t.Fatalf("the test api is %q", resolved.APIURL)
		}
		if resolved.Issuer != "https://idp.blcks-test.de/realms/blcks" {
			t.Fatalf("the test issuer is %q", resolved.Issuer)
		}
	})

	t.Run("local is the stack on this machine", func(t *testing.T) {
		resolved, err := environment.Resolve("local")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if resolved.APIURL != "http://localhost:8080" {
			t.Fatalf("the local api is %q", resolved.APIURL)
		}
		if resolved.Issuer != "http://localhost:8081/realms/blcks" {
			t.Fatalf("the local issuer is %q", resolved.Issuer)
		}
	})

	t.Run("a name is taken however it was typed", func(t *testing.T) {
		for _, name := range []string{"LOCAL", " local ", "Local"} {
			resolved, err := environment.Resolve(name)
			if err != nil {
				t.Fatalf("Resolve(%q): %v", name, err)
			}
			if resolved.Name != environment.Local {
				t.Fatalf("Resolve(%q) is %q", name, resolved.Name)
			}
		}
	})

	t.Run("an unknown name says what there is instead of guessing", func(t *testing.T) {
		_, err := environment.Resolve("staging")
		if err == nil {
			t.Fatal("expected an error")
		}
		for _, name := range environment.Names() {
			if !strings.Contains(err.Error(), name) {
				t.Fatalf("error %q does not mention %q", err, name)
			}
		}
	})
}

func TestEveryEnvironmentIsUsable(t *testing.T) {
	// A half-filled row would fail at the first request rather than here.
	for _, name := range environment.Names() {
		resolved, err := environment.Resolve(name)
		if err != nil {
			t.Fatalf("Resolve(%q): %v", name, err)
		}
		if resolved.APIURL == "" || resolved.Issuer == "" || resolved.ClientID == "" {
			t.Fatalf("environment %q is incomplete: %+v", name, resolved)
		}
		if strings.HasSuffix(resolved.APIURL, "/") {
			t.Fatalf("environment %q has a trailing slash in its api url", name)
		}
	}
}

func TestTheThreeEnvironmentsAreTheWholeSet(t *testing.T) {
	names := environment.Names()

	if strings.Join(names, ",") != "local,prod,test" {
		t.Fatalf("the environments are %v", names)
	}
}

func TestEnvironmentsDoNotShareAnApi(t *testing.T) {
	// Sessions are stored per api url, so two environments on one url would share a login.
	seen := map[string]string{}
	for _, name := range environment.Names() {
		resolved, _ := environment.Resolve(name)
		if other, found := seen[resolved.APIURL]; found {
			t.Fatalf("%q and %q share the api url %q", name, other, resolved.APIURL)
		}
		seen[resolved.APIURL] = name
	}
}
