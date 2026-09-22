package cli

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"strings"
	"testing"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/output"
)

// exit runs one command line the way the process does, and answers the exit code with what went
// to each stream. It is what the exit code contract is tested through.
func exit(t *testing.T, backend *fakeBackend, signedIn bool, args ...string) (code int, stdout string, stderr string) {
	t.Helper()

	dir := install(t, backend, signedIn)

	var out, errOut bytes.Buffer
	code = execute(context.Background(), append(args, "--config-home", dir.Path()), &out, &errOut)
	return code, out.String(), errOut.String()
}

func aWhoami(user, tenant string) api.WhoamiResponse {
	return api.WhoamiResponse{Authenticated: true, Username: &user, Tenant: &tenant}
}

// Every command is what an agent reads first, so each one says what it does and shows how.
func TestEveryCommandExplainsItselfWithAnExample(t *testing.T) {
	var walk func(command *cobra.Command)
	walk = func(command *cobra.Command) {
		if strings.TrimSpace(command.Long) == "" {
			t.Errorf("%s has no long description", command.CommandPath())
		}
		if strings.TrimSpace(command.Example) == "" {
			t.Errorf("%s has no example", command.CommandPath())
		}
		for _, child := range command.Commands() {
			walk(child)
		}
	}
	walk(newRootCommand())
}

// The root help is where a reader learns what an exit code means, because a code is what a script
// reads and there is nowhere else to look it up.
//
// The help no longer shows the shape of a json error. That shape is a promise all the same, and
// [TestAnErrorInJSONIsOneObjectOnStderr] holds it against what the CLI writes rather than against
// what the help says about it.
func TestTheRootHelpStatesTheExitCodes(t *testing.T) {
	long := newRootCommand().Long

	for _, want := range []string{"exit code", "0  done", "1  failed", "2  usage", "3  not logged in", "4  nothing"} {
		if !strings.Contains(long, want) {
			t.Errorf("the root help should say %q, got:\n%s", want, long)
		}
	}

	// what a command writes where, which is what makes the codes worth reading
	for _, want := range []string{"stdout", "stderr"} {
		if !strings.Contains(long, want) {
			t.Errorf("the root help should say %q, got:\n%s", want, long)
		}
	}
}

func TestAWrongCommandLineExitsUsage(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{Items: []api.ServiceResponse{}, Total: 0}),
	})

	for _, args := range [][]string{
		{"no-such-command"},
		{"services", "list", "--no-such-flag"},
		{"services", "list", "an-argument"},
		{"services", "get"},
		{"services", "get", "--name", "a", "--resource-id", "b"},
		{"version", "--format", "xml"},
		{"services", "list", "--format", "xml"},
	} {
		code, stdout, stderr := exit(t, backend, true, args...)
		if code != ExitUsage {
			t.Errorf("%v: want exit %d, got %d (%q)", args, ExitUsage, code, stderr)
		}
		if stdout != "" {
			t.Errorf("%v: want nothing on stdout, got %q", args, stdout)
		}
		if !strings.HasPrefix(stderr, "error: ") {
			t.Errorf("%v: want the error on stderr, got %q", args, stderr)
		}
	}
}

func TestNoSessionExitsSignedOut(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/whoami": static(api.WhoamiResponse{Authenticated: false}),
	})

	code, _, stderr := exit(t, backend, false, "environments", "list")
	if code != ExitSignedOut {
		t.Errorf("a machine that never signed in should exit %d, got %d (%q)", ExitSignedOut, code, stderr)
	}
	if !strings.Contains(stderr, "blcks-cli auth login") {
		t.Errorf("the error should say what to do, got %q", stderr)
	}

	// The backend not knowing the session is the same answer as there being none.
	code, _, stderr = exit(t, backend, true, "auth", "whoami")
	if code != ExitSignedOut {
		t.Errorf("a session the backend rejects should exit %d, got %d (%q)", ExitSignedOut, code, stderr)
	}
}

func TestNothingByThatNameExitsNotFound(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("site", "aaaabbbbcccc", "pages")},
			Total: 1,
		}),
		"/api/v1/environments": static([]api.EnvironmentResponse{anEnvironment("default", "ddddeeeeffff")}),
		// No route for one environment, so the backend answers 404 to the get itself.
	})

	code, _, stderr := exit(t, backend, true, "services", "get", "--name", "blog")
	if code != ExitNotFound {
		t.Errorf("a name the tenant has not got should exit %d, got %d (%q)", ExitNotFound, code, stderr)
	}
	if !strings.Contains(stderr, "available: site") {
		t.Errorf("the error should list what there is, got %q", stderr)
	}

	code, _, stderr = exit(t, backend, true, "environments", "get", "--name", "default")
	if code != ExitNotFound {
		t.Errorf("a 404 from the backend should exit %d, got %d (%q)", ExitNotFound, code, stderr)
	}
}

func TestAnythingElseExitsFailure(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
	})

	code, _, stderr := exit(t, backend, true, "java-spring", "upload-artifact", "/no/such/archive.jar", "--name", "app")
	if code != ExitFailure {
		t.Errorf("a file that cannot be read should exit %d, got %d (%q)", ExitFailure, code, stderr)
	}
}

func TestAnErrorInJSONIsOneObjectOnStderr(t *testing.T) {
	backend := newBackend(map[string]route{})

	code, stdout, stderr := exit(t, backend, false, "environments", "list", "--format", "json")
	if code != ExitSignedOut {
		t.Fatalf("want exit %d, got %d (%q)", ExitSignedOut, code, stderr)
	}
	if stdout != "" {
		t.Errorf("stdout stays the answer alone, got %q", stdout)
	}

	var failure output.Failure
	if err := json.Unmarshal([]byte(stderr), &failure); err != nil {
		t.Fatalf("stderr is not one json object: %v (%q)", err, stderr)
	}
	if failure.Exit != ExitSignedOut || !strings.Contains(failure.Error, "blcks-cli auth login") {
		t.Errorf("unexpected failure %+v", failure)
	}

	// A format that will not parse is reported as text: the error is about the format.
	_, _, stderr = exit(t, backend, false, "environments", "list", "--format", "xml")
	if !strings.HasPrefix(stderr, "error: ") {
		t.Errorf("a bad format should be reported as text, got %q", stderr)
	}
}

func TestWhoamiAnswersTheSessionInTextAndJSON(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/whoami": static(aWhoami("pelle", "acme")),
	})

	stdout, stderr, err := run(t, backend, "auth", "whoami")
	if err != nil {
		t.Fatal(err)
	}
	if stderr != "" {
		t.Errorf("want nothing on stderr, got %q", stderr)
	}
	for _, want := range []string{"environment  under-test", "user         pelle", "account      acme", "config       "} {
		if !strings.Contains(stdout, want) {
			t.Errorf("want %q in the text form, got:\n%s", want, stdout)
		}
	}

	stdout, _, err = run(t, backend, "auth", "whoami", "--format", "json")
	if err != nil {
		t.Fatal(err)
	}
	var answer whoamiAnswer
	if err := json.Unmarshal([]byte(stdout), &answer); err != nil {
		t.Fatalf("stdout is not json: %v (%q)", err, stdout)
	}
	if answer.Environment != "under-test" || answer.User == nil || *answer.User != "pelle" ||
		answer.Tenant == nil || *answer.Tenant != "acme" || answer.Config == "" || answer.API == "" {
		t.Errorf("unexpected answer %+v", answer)
	}
}

func TestVersionAnswersInTextAndJSON(t *testing.T) {
	backend := newBackend(map[string]route{})

	code, stdout, _ := exit(t, backend, false, "version")
	if code != ExitOK || strings.TrimSpace(stdout) != Version {
		t.Errorf("want the bare version, got %d %q", code, stdout)
	}

	code, stdout, _ = exit(t, backend, false, "version", "--format", "json")
	if code != ExitOK {
		t.Fatalf("want exit 0, got %d", code)
	}
	var answer versionAnswer
	if err := json.Unmarshal([]byte(stdout), &answer); err != nil {
		t.Fatalf("stdout is not json: %v (%q)", err, stdout)
	}
	if answer.Version != Version {
		t.Errorf("want %q, got %+v", Version, answer)
	}
}

// A refusal prints the words of the backend, not the JSON they came in.
func TestARefusalPrintsTheMessageOfTheBackend(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static(refused{
			status: http.StatusBadRequest,
			body: api.ValidationErrorResponse{Errors: []api.ErrorMessageResponse{
				{Code: "REJECTED", Field: "", Message: "environment 'e' still has servers ('web-1')"},
			}},
		}),
	})

	code, _, stderr := exit(t, backend, true, "environments", "list")
	if code != ExitFailure {
		t.Errorf("a refusal should exit %d, got %d (%q)", ExitFailure, code, stderr)
	}
	if !strings.Contains(stderr, "environment 'e' still has servers ('web-1')") {
		t.Errorf("the error should carry the message of the backend, got %q", stderr)
	}
	if strings.Contains(stderr, "{") {
		t.Errorf("raw json reached the terminal: %q", stderr)
	}
}
