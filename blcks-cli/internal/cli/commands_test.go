package cli

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
	"github.com/pellepelster/blcks/blcks-cli/internal/environment"
)

// route answers one path of the fake backend. It is given the query, because what a command put
// there is half of what these tests check.
type route func(url.Values) any

// static is a route that answers the same thing whatever the query says.
func static(answer any) route { return func(url.Values) any { return answer } }

// refused is what a route answers to refuse the request: the status, and the body the backend
// would send with it.
type refused struct {
	status int
	body   any
}

// fakeBackend is the API a command test runs against: a path answers a value, and what the command
// asked for is kept so the test can look at it.
type fakeBackend struct {
	routes  map[string]route
	queries map[string]url.Values

	// bodies is what a command sent, by path. An upload is kept whole, so a test can look for
	// the file that should be in it.
	bodies map[string]string

	// lengths is what a request said it would send, by path. A body that is streamed declares
	// its length; one that is chunked says -1.
	lengths map[string]int64
}

func newBackend(routes map[string]route) *fakeBackend {
	return &fakeBackend{
		routes:  routes,
		queries: map[string]url.Values{},
		bodies:  map[string]string{},
		lengths: map[string]int64{},
	}
}

func (b *fakeBackend) ServeHTTP(writer http.ResponseWriter, request *http.Request) {
	b.queries[request.URL.Path] = request.URL.Query()

	if request.Body != nil {
		if body, err := io.ReadAll(request.Body); err == nil && len(body) > 0 {
			b.bodies[request.URL.Path] = string(body)
			b.lengths[request.URL.Path] = request.ContentLength
		}
	}

	answer, found := b.routes[request.URL.Path]
	if !found {
		writer.WriteHeader(http.StatusNotFound)
		fmt.Fprintf(writer, "no route for %s", request.URL.Path)
		return
	}

	writer.Header().Set("Content-Type", "application/json")
	value := answer(request.URL.Query())
	if refusal, ok := value.(refused); ok {
		writer.WriteHeader(refusal.status)
		value = refusal.body
	}
	if err := json.NewEncoder(writer).Encode(value); err != nil {
		panic(err)
	}
}

// run executes the CLI against [backend] and answers what went to each stream.
func run(t *testing.T, backend *fakeBackend, args ...string) (stdout string, stderr string, err error) {
	t.Helper()
	return runAs(t, backend, true, args...)
}

// runSignedOut is [run] on a machine that never signed in: its configuration directory holds
// no token for the installation under test.
func runSignedOut(t *testing.T, backend *fakeBackend, args ...string) (stdout string, stderr string, err error) {
	t.Helper()
	return runAs(t, backend, false, args...)
}

// runAs executes the CLI against [backend], having stored a session first when [signedIn].
//
// The installation is swapped rather than configured: which one the CLI reaches is deliberately
// not a flag, so a test that wants its own server is what [resolveEnvironment] exists for.
func runAs(t *testing.T, backend *fakeBackend, signedIn bool, args ...string) (stdout string, stderr string, err error) {
	t.Helper()

	dir := install(t, backend, signedIn)

	var out, errOut bytes.Buffer
	root := newRootCommand()
	root.SetOut(&out)
	root.SetErr(&errOut)
	root.SetArgs(append(args, "--config-home", dir.Path()))

	err = root.ExecuteContext(context.Background())
	return out.String(), errOut.String(), err
}

// install serves [backend] as the installation the CLI reaches for the rest of the test, and
// answers a configuration directory that holds a session for it when [signedIn].
func install(t *testing.T, backend *fakeBackend, signedIn bool) *config.Dir {
	t.Helper()

	server := httptest.NewServer(backend)
	t.Cleanup(server.Close)

	dir := config.At(t.TempDir())
	if signedIn {
		token := config.Token{AccessToken: "an-access-token", Expires: time.Now().Add(time.Hour)}
		if err := dir.SaveToken(server.URL, token); err != nil {
			t.Fatal(err)
		}
	}

	previous := resolveEnvironment
	resolveEnvironment = func(string) (environment.Environment, error) {
		return environment.Environment{Name: "under-test", APIURL: server.URL}, nil
	}
	t.Cleanup(func() { resolveEnvironment = previous })

	return dir
}

func anEnvironment(name, resourceID string) api.EnvironmentResponse {
	return api.EnvironmentResponse{
		Id:         "id-of-" + name,
		ResourceId: resourceID,
		Name:       name,
		Status:     "ready",
		StatusTone: "positive",
		Health:     "healthy",
		Created:    time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
	}
}

func aService(name, resourceID, serviceType string) api.ServiceResponse {
	return api.ServiceResponse{
		Id:                "id-of-" + name,
		ResourceId:        resourceID,
		Name:              name,
		Type:              serviceType,
		Status:            "ready",
		StatusTone:        "positive",
		Health:            "healthy",
		Created:           time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
		EnvironmentStatus: []api.ServiceEnvironmentStatusResponse{},
	}
}

func aDeployment(id, resourceID, service, environmentName string, version int32) api.DeploymentResponse {
	return api.DeploymentResponse{
		Id:          id,
		ResourceId:  resourceID,
		Service:     api.DeploymentServiceResponse{Id: "id-of-" + service, Name: service, Type: "pages"},
		Environment: api.DeploymentEnvironmentResponse{Id: "id-of-" + environmentName, Name: environmentName, Tenant: "tenant1"},
		Version:     version,
		Status:      "running",
		StatusTone:  "positive",
		Health:      "healthy",
		Created:     time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
	}
}

func aDomain(name, resourceID string) api.DomainResponse {
	return api.DomainResponse{
		Id:         "id-of-" + name,
		ResourceId: resourceID,
		Name:       name,
		Status:     "ready",
		StatusTone: "positive",
		Health:     "healthy",
		Created:    time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
	}
}

func TestListPrintsColumnsOnStdoutAndNothingElse(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static([]api.EnvironmentResponse{
			anEnvironment("default", "aaaabbbbcccc"),
			anEnvironment("staging", "ddddeeeeffff"),
		}),
	})

	stdout, stderr, err := run(t, backend, "environments", "list")
	if err != nil {
		t.Fatal(err)
	}

	lines := strings.Split(strings.TrimRight(stdout, "\n"), "\n")
	if len(lines) != 3 {
		t.Fatalf("want a header and two rows, got %q", stdout)
	}
	if !strings.HasPrefix(lines[0], "NAME") || !strings.Contains(lines[0], "RESOURCE ID") {
		t.Errorf("unexpected header %q", lines[0])
	}
	if !strings.Contains(lines[1], "default") || !strings.Contains(lines[1], "aaaabbbbcccc") {
		t.Errorf("unexpected row %q", lines[1])
	}
	if stderr != "" {
		t.Errorf("nothing but the answer should be printed, got %q on stderr", stderr)
	}
}

func TestListJSONIsWhatTheAPIAnswered(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static([]api.EnvironmentResponse{anEnvironment("default", "aaaabbbbcccc")}),
	})

	stdout, stderr, err := run(t, backend, "environments", "list", "--format", "json")
	if err != nil {
		t.Fatal(err)
	}
	if stderr != "" {
		t.Errorf("want nothing on stderr, got %q", stderr)
	}

	var decoded []api.EnvironmentResponse
	if err := json.Unmarshal([]byte(stdout), &decoded); err != nil {
		t.Fatalf("stdout is not json: %v (%q)", err, stdout)
	}
	if len(decoded) != 1 || decoded[0].ResourceId != "aaaabbbbcccc" {
		t.Errorf("unexpected answer %+v", decoded)
	}
}

func TestAnEmptyListSaysSoOnStderrAndLeavesStdoutPipeable(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static([]api.EnvironmentResponse{}),
	})

	stdout, stderr, err := run(t, backend, "environments", "list")
	if err != nil {
		t.Fatal(err)
	}
	if stdout != "" {
		t.Errorf("want an empty stdout, got %q", stdout)
	}
	if !strings.Contains(stderr, "no environments") {
		t.Errorf("want a note on stderr, got %q", stderr)
	}

	// In json the empty list is still the answer, so a program reading stdout needs no special case.
	stdout, _, err = run(t, backend, "environments", "list", "--format", "json")
	if err != nil {
		t.Fatal(err)
	}
	if strings.TrimSpace(stdout) != "[]" {
		t.Errorf("want the empty array, got %q", stdout)
	}
}

func TestGetFindsTheEntityByNameAndByResourceID(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static([]api.EnvironmentResponse{
			anEnvironment("default", "aaaabbbbcccc"),
			anEnvironment("staging", "ddddeeeeffff"),
		}),
		"/api/v1/environments/id-of-staging": static(anEnvironment("staging", "ddddeeeeffff")),
	})

	for _, args := range [][]string{
		{"environments", "get", "--name", "staging"},
		{"environments", "get", "--resource-id", "ddddeeeeffff"},
	} {
		stdout, stderr, err := run(t, backend, args...)
		if err != nil {
			t.Fatalf("%v: %v", args, err)
		}
		if !strings.Contains(stdout, "staging") || !strings.Contains(stdout, "ddddeeeeffff") {
			t.Errorf("%v: unexpected answer %q", args, stdout)
		}
		if stderr != "" {
			t.Errorf("%v: want nothing on stderr, got %q", args, stderr)
		}
	}
}

func TestGetNeedsExactlyOneOfNameAndResourceID(t *testing.T) {
	backend := newBackend(map[string]route{})

	if _, _, err := run(t, backend, "environments", "get"); err == nil {
		t.Error("a get with neither flag should fail")
	}
	if _, _, err := run(t, backend, "environments", "get", "--name", "a", "--resource-id", "b"); err == nil {
		t.Error("a get with both flags should fail")
	}
}

func TestAnUnknownNameSaysWhatIsThere(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static([]api.EnvironmentResponse{anEnvironment("default", "aaaabbbbcccc")}),
	})

	_, _, err := run(t, backend, "environments", "get", "--name", "stagng")
	if err == nil {
		t.Fatal("an unknown name should fail")
	}
	if !strings.Contains(err.Error(), "stagng") || !strings.Contains(err.Error(), "default") {
		t.Errorf("the error should name what was looked for and what is there, got %q", err)
	}
}

func TestAnUnknownFormatIsRefused(t *testing.T) {
	_, _, err := run(t, newBackend(map[string]route{}), "environments", "list", "--format", "yaml")
	if err == nil {
		t.Fatal("an unknown format should fail")
	}
	if !strings.Contains(err.Error(), "json") {
		t.Errorf("the error should list the formats, got %q", err)
	}
}

func TestServiceListPassesTheTypeToTheBackend(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("site", "aaaabbbbcccc", "pages")},
			Total: 1,
		}),
	})

	if _, _, err := run(t, backend, "services", "list", "--type", "pages"); err != nil {
		t.Fatal(err)
	}
	if got := backend.queries["/api/v1/services"].Get("type"); got != "pages" {
		t.Errorf("the type should reach the backend, got %q", got)
	}
}

func TestDeploymentGetTakesTheRolloutRunningNow(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("site", "aaaabbbbcccc", "pages")},
			Total: 1,
		}),
		"/api/v1/deployments": func(query url.Values) any {
			// Without a version the active rollout is what is asked for, and the backend is what
			// knows which that is.
			if query.Get("active") != "true" {
				return api.PagedResponseDeploymentResponse{Total: 0}
			}
			return api.PagedResponseDeploymentResponse{
				Items: []api.DeploymentResponse{aDeployment("id-3", "cccc33334444", "site", "default", 3)},
				Total: 1,
			}
		},
		"/api/v1/deployments/id-3": static(aDeployment("id-3", "cccc33334444", "site", "default", 3)),
		"/api/v1/environments":     static([]api.EnvironmentResponse{anEnvironment("default", "ddddeeeeffff")}),
	})

	stdout, _, err := run(t, backend, "deployments", "get", "--service-name", "site", "--environment", "default")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(stdout, "cccc33334444") {
		t.Errorf("unexpected answer %q", stdout)
	}
	if got := backend.queries["/api/v1/deployments"].Get("service"); got != "id-of-site" {
		t.Errorf("the service id should reach the backend, got %q", got)
	}
}

func TestDeploymentGetReadsTheHistoryForAVersion(t *testing.T) {
	history := api.PagedResponseDeploymentResponse{
		Items: []api.DeploymentResponse{
			aDeployment("id-3", "cccc33334444", "site", "default", 3),
			aDeployment("id-2", "bbbb22223333", "site", "default", 2),
		},
		Total: 2,
	}
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("site", "aaaabbbbcccc", "pages")},
			Total: 1,
		}),
		"/api/v1/deployments":      static(history),
		"/api/v1/deployments/id-2": static(aDeployment("id-2", "bbbb22223333", "site", "default", 2)),
		"/api/v1/environments":     static([]api.EnvironmentResponse{anEnvironment("default", "ddddeeeeffff")}),
	})

	stdout, _, err := run(t, backend,
		"deployments", "get", "--service-name", "site", "--environment", "default", "--version", "2")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(stdout, "bbbb22223333") {
		t.Errorf("unexpected answer %q", stdout)
	}
	if got := backend.queries["/api/v1/deployments"].Get("active"); got != "" {
		t.Errorf("a version asks for the history, so active should not be set, got %q", got)
	}

	// A version the service never had is a failure that names the service and the environment.
	_, _, err = run(t, backend,
		"deployments", "get", "--service-name", "site", "--environment", "default", "--version", "9")
	if err == nil {
		t.Fatal("an unknown version should fail")
	}
	if !strings.Contains(err.Error(), "site") || !strings.Contains(err.Error(), "default") {
		t.Errorf("unexpected error %q", err)
	}
}

func TestDeploymentGetHasNoNameFlag(t *testing.T) {
	// A deployment has no name, so naming one by --name is a mistake the CLI has to refuse rather
	// than answer with one of several rollouts.
	_, _, err := run(t, newBackend(map[string]route{}), "deployments", "get", "--name", "site")
	if err == nil {
		t.Fatal("--name should not exist on deployments get")
	}
	if !strings.Contains(err.Error(), "name") {
		t.Errorf("unexpected error %q", err)
	}
}

func TestDomainVerifyPrintsTheRecordsAndTheState(t *testing.T) {
	verified := time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC)
	backend := newBackend(map[string]route{
		"/api/v1/domains": static(api.PagedResponseDomainResponse{
			Items: []api.DomainResponse{aDomain("example.com", "aaaabbbbcccc")},
			Total: 1,
		}),
		"/api/v1/domains/id-of-example.com/verify": static(api.DomainVerifyResponse{
			Verified: &verified,
			Entries: []api.DnsEntryResponse{
				{
					Type:          "TXT",
					Name:          "_blcks-verification.example.com",
					ExpectedValue: "blcks-verification=0123",
					Health:        "OK",
					ActualValues:  []string{"blcks-verification=0123"},
				},
				{Type: "A", Name: "example.com", ExpectedValue: "192.0.2.1", Health: "MISSING", ActualValues: []string{}},
			},
		}),
	})

	stdout, _, err := run(t, backend, "domains", "verify", "--name", "example.com")
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"2026-01-02T03:04:05Z", "TXT record", "_blcks-verification.example.com", "blcks-verification=0123", "A record", "192.0.2.1"} {
		if !strings.Contains(stdout, want) {
			t.Errorf("answer %q lacks %q", stdout, want)
		}
	}
}

func TestDomainGetUsesTheDNSNameAsTheName(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/domains": static(api.PagedResponseDomainResponse{
			Items: []api.DomainResponse{aDomain("example.com", "aaaabbbbcccc")},
			Total: 1,
		}),
		"/api/v1/domains/id-of-example.com": static(aDomain("example.com", "aaaabbbbcccc")),
	})

	stdout, _, err := run(t, backend, "domains", "get", "--name", "example.com")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(stdout, "example.com") {
		t.Errorf("unexpected answer %q", stdout)
	}
}

func TestListAllWalksEveryPage(t *testing.T) {
	// A page that is full and does not reach the total is followed by another; a short one ends
	// the walk. Both rules are what a tenant with more than one page depends on.
	pages := [][]int{make([]int, pageSize), make([]int, 3)}
	read := 0

	all, err := listAll(func(page int32) ([]int, int64, error) {
		read++
		return pages[page], int64(pageSize + 3), nil
	})
	if err != nil {
		t.Fatal(err)
	}
	if read != 2 {
		t.Errorf("want two pages read, got %d", read)
	}
	if len(all) != pageSize+3 {
		t.Errorf("want %d entries, got %d", pageSize+3, len(all))
	}
}

func TestListAllStopsWhenAPageReachesTheTotal(t *testing.T) {
	read := 0

	all, err := listAll(func(page int32) ([]int, int64, error) {
		read++
		return make([]int, pageSize), int64(pageSize), nil
	})
	if err != nil {
		t.Fatal(err)
	}
	if read != 1 {
		t.Errorf("a full page that reaches the total is the last one, but %d pages were read", read)
	}
	if len(all) != pageSize {
		t.Errorf("want %d entries, got %d", pageSize, len(all))
	}
}

func anArtifact(generation int32, filename string) api.ArtifactResponse {
	return api.ArtifactResponse{
		Id:         "id-of-artifact",
		ResourceId: "aaaabbbbcccc",
		Service:    "id-of-app",
		Name:       javaSpringJarArtifact,
		Generation: generation,
		Filename:   filename,
		SizeBytes:  12,
		Sha256:     "0000111122223333",
		Created:    time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
	}
}

// anArchive writes a file for an upload to send, and answers its path.
func anArchive(t *testing.T, name string) string {
	t.Helper()

	path := filepath.Join(t.TempDir(), name)
	if err := os.WriteFile(path, []byte("the-jar-bytes"), 0o600); err != nil {
		t.Fatal(err)
	}
	return path
}

func TestJavaSpringUploadArtifactSendsTheFileAndAnswersTheGeneration(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/services/id-of-app/artifacts/" + javaSpringJarArtifact: static(anArtifact(3, "app.jar")),
		"/api/v1/services/java-spring/id-of-app":                        static(aJavaSpringService("app")),
	})

	stdout, stderr, err := run(t, backend, "java-spring", "upload-artifact", anArchive(t, "app.jar"), "--name", "app")
	if err != nil {
		t.Fatal(err)
	}

	body := backend.bodies["/api/v1/services/id-of-app/artifacts/"+javaSpringJarArtifact]
	if !strings.Contains(body, "the-jar-bytes") {
		t.Errorf("the file should be in the upload, got %q", body)
	}
	if !strings.Contains(body, "app.jar") {
		t.Errorf("the upload should name the file, got %q", body)
	}

	// The artifact is the answer, and that it was stored is a note.
	if !strings.Contains(stdout, "3") || !strings.Contains(stdout, "app.jar") {
		t.Errorf("unexpected answer %q", stdout)
	}
	if !strings.Contains(stderr, "generation 3") {
		t.Errorf("the note should name the generation, got %q", stderr)
	}
}

func TestJavaSpringUploadArtifactTakesTheServiceByResourceID(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/services/id-of-app/artifacts/" + javaSpringJarArtifact: static(anArtifact(1, "app.jar")),
		"/api/v1/services/java-spring/id-of-app":                        static(aJavaSpringService("app")),
	})

	if _, _, err := run(t, backend,
		"java-spring", "upload-artifact", anArchive(t, "app.jar"), "--resource-id", "aaaabbbbcccc"); err != nil {
		t.Fatal(err)
	}
	if _, sent := backend.bodies["/api/v1/services/id-of-app/artifacts/"+javaSpringJarArtifact]; !sent {
		t.Error("the resource id should reach the same service the name does")
	}
}

func TestJavaSpringUploadArtifactRefusesAnotherServiceType(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("site", "aaaabbbbcccc", "pages")},
			Total: 1,
		}),
	})

	_, _, err := run(t, backend, "java-spring", "upload-artifact", anArchive(t, "app.jar"), "--name", "site")
	if err == nil {
		t.Fatal("a service of another type should be refused")
	}
	if !strings.Contains(err.Error(), "pages") || !strings.Contains(err.Error(), "java-spring") {
		t.Errorf("the error should name both types, got %q", err)
	}
}

func TestJavaSpringUploadArtifactNeedsExactlyOneOfNameAndResourceID(t *testing.T) {
	backend := newBackend(map[string]route{})
	archive := anArchive(t, "app.jar")

	if _, _, err := run(t, backend, "java-spring", "upload-artifact", archive); err == nil {
		t.Error("an upload with neither flag should fail")
	}
	if _, _, err := run(t, backend,
		"java-spring", "upload-artifact", archive, "--name", "a", "--resource-id", "b"); err == nil {
		t.Error("an upload with both flags should fail")
	}
}

func aJavaSpringService(name string) api.JavaSpringResponse {
	return api.JavaSpringResponse{
		Id:                "id-of-" + name,
		Name:              name,
		Type:              javaSpringType,
		Status:            "ready",
		StatusTone:        "positive",
		Health:            "healthy",
		Created:           time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
		Ports:             []api.JavaSpringPortResponse{},
		Environment:       map[string]string{},
		Links:             []api.ServiceLinkResponse{},
		EnvironmentStatus: []api.ServiceEnvironmentStatusResponse{},
		Endpoints:         []api.JavaSpringEndpointResponse{},
	}
}

// TestJavaSpringUploadArtifactSelectsWhatItUploaded covers the second half of the command: the
// bytes are stored, and the service is then told to run them.
func TestJavaSpringUploadArtifactSelectsWhatItUploaded(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/services/id-of-app/artifacts/" + javaSpringJarArtifact: static(anArtifact(2, "app.jar")),
		"/api/v1/services/java-spring/id-of-app":                        static(aJavaSpringService("app")),
	})

	_, stderr, err := run(t, backend, "java-spring", "upload-artifact", anArchive(t, "app.jar"), "--name", "app")
	if err != nil {
		t.Fatal(err)
	}

	selected, sent := backend.bodies["/api/v1/services/java-spring/id-of-app"]
	if !sent {
		t.Fatal("the upload should select what it stored")
	}
	// Only the artifact is posted: every other field left out keeps what the service holds.
	var request map[string]any
	if err := json.Unmarshal([]byte(selected), &request); err != nil {
		t.Fatal(err)
	}
	if request["artifact"] != "id-of-artifact" {
		t.Errorf("the stored artifact should be selected, got %v", request["artifact"])
	}
	if len(request) != 1 {
		t.Errorf("only the artifact should be posted, got %v", request)
	}
	if !strings.Contains(stderr, "generation 2") {
		t.Errorf("the note should say what the service now runs, got %q", stderr)
	}
}

func TestServiceDeployNamesTheServiceTheEnvironmentAndTheServerType(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/environments": static([]api.EnvironmentResponse{anEnvironment("default", "ddddeeeeffff")}),
		"/api/v1/server-types": static([]api.ServerTypeResponse{
			{Id: "id-of-small", Name: "small", ProviderName: "libvirt-local", ProviderType: "libvirt"},
		}),
		"/api/v1/deployments": static(aDeployment("id-1", "aaaa11112222", "app", "default", 1)),
	})

	stdout, stderr, err := run(t, backend,
		"services", "deploy", "--service-name", "app", "--environment", "default", "--server-type", "small")
	if err != nil {
		t.Fatal(err)
	}

	var request map[string]any
	if err := json.Unmarshal([]byte(backend.bodies["/api/v1/deployments"]), &request); err != nil {
		t.Fatal(err)
	}
	if request["service"] != "id-of-app" {
		t.Errorf("the service should reach the backend by id, got %v", request["service"])
	}
	if request["environment"] != "id-of-default" {
		t.Errorf("the environment should reach the backend by id, got %v", request["environment"])
	}
	if request["serverType"] != "id-of-small" {
		t.Errorf("the server type should reach the backend by id, got %v", request["serverType"])
	}

	if !strings.Contains(stdout, "aaaa11112222") {
		t.Errorf("the deployment is the answer, got %q", stdout)
	}
	if !strings.Contains(stderr, "default") {
		t.Errorf("the note should name the environment, got %q", stderr)
	}
}

// A rollout onto a machine that is already there needs no server type, and one left out is not
// posted at all - the backend reads it only on the first rollout.
func TestServiceDeployLeavesOutAServerTypeItWasNotGiven(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/environments": static([]api.EnvironmentResponse{anEnvironment("default", "ddddeeeeffff")}),
		"/api/v1/deployments":  static(aDeployment("id-2", "bbbb33334444", "app", "default", 2)),
	})

	if _, _, err := run(t, backend,
		"services", "deploy", "--service-resource-id", "aaaabbbbcccc", "--env-resource-id", "ddddeeeeffff"); err != nil {
		t.Fatal(err)
	}

	var request map[string]any
	if err := json.Unmarshal([]byte(backend.bodies["/api/v1/deployments"]), &request); err != nil {
		t.Fatal(err)
	}
	if _, present := request["serverType"]; present {
		t.Errorf("a server type that was not given should not be posted, got %v", request)
	}
	// The server types are not even read, so a tenant deploying onto an existing machine does
	// not need a name for one.
	if _, read := backend.queries["/api/v1/server-types"]; read {
		t.Error("the server types should not be read without --server-type")
	}
}

func TestServiceDeployNeedsBothAServiceAndAnEnvironment(t *testing.T) {
	backend := newBackend(map[string]route{})

	if _, _, err := run(t, backend, "services", "deploy", "--service-name", "app"); err == nil {
		t.Error("a deploy without an environment should fail")
	}
	if _, _, err := run(t, backend, "services", "deploy", "--environment", "default"); err == nil {
		t.Error("a deploy without a service should fail")
	}
	if _, _, err := run(t, backend,
		"services", "deploy", "--service-name", "app", "--service-resource-id", "b", "--environment", "default"); err == nil {
		t.Error("a deploy naming the service twice should fail")
	}
}

// The upload is streamed rather than buffered, which is what makes a progress bar mean
// anything. The request therefore has to declare its length: a chunked body is one a proxy may
// buffer whole, and one no bar can be drawn against.
func TestJavaSpringUploadArtifactStreamsWithADeclaredLength(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/services/id-of-app/artifacts/" + javaSpringJarArtifact: static(anArtifact(1, "app.jar")),
		"/api/v1/services/java-spring/id-of-app":                        static(aJavaSpringService("app")),
	})

	archive := anArchive(t, "app.jar")
	if _, _, err := run(t, backend, "java-spring", "upload-artifact", archive, "--name", "app"); err != nil {
		t.Fatal(err)
	}

	path := "/api/v1/services/id-of-app/artifacts/" + javaSpringJarArtifact
	body := backend.bodies[path]

	if declared := backend.lengths[path]; declared != int64(len(body)) {
		t.Errorf("the request should declare what it sends, declared %d and sent %d", declared, len(body))
	}
	// the framing is built by hand now, so the whole of it is worth asserting
	if !strings.Contains(body, `name="file"; filename="app.jar"`) {
		t.Errorf("the part should name the field and the file, got %q", body)
	}
	if !strings.Contains(body, "the-jar-bytes") {
		t.Errorf("the file should be in the upload, got %q", body)
	}
	if !strings.HasSuffix(strings.TrimSpace(body), "--") {
		t.Errorf("the body should be closed by its boundary, got %q", body)
	}
}

// Nothing is drawn where a bar cannot be: what a test, a pipe or a build log gets is the notes
// alone, on stderr, with no carriage returns in them.
func TestJavaSpringUploadArtifactDrawsNoBarWithoutATerminal(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
		"/api/v1/services/id-of-app/artifacts/" + javaSpringJarArtifact: static(anArtifact(1, "app.jar")),
		"/api/v1/services/java-spring/id-of-app":                        static(aJavaSpringService("app")),
	})

	_, stderr, err := run(t, backend, "java-spring", "upload-artifact", anArchive(t, "app.jar"), "--name", "app")
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(stderr, "\r") {
		t.Errorf("a bar should not be drawn where there is no terminal, got %q", stderr)
	}
}

func aServerType(name string, cpus int32, memory, diskSize int64) api.ServerTypeResponse {
	return api.ServerTypeResponse{
		Id:           "id-of-" + name,
		Name:         name,
		ProviderName: "libvirt-local",
		ProviderType: "libvirt",
		Cpus:         cpus,
		Memory:       memory,
		DiskSize:     diskSize,
		DiskType:     "ssd",
	}
}

func TestServerTypesListPrintsWhatCanBeDeployedOnto(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/server-types": static([]api.ServerTypeResponse{
			aServerType("small", 2, 2048, 8),
			aServerType("large", 4, 4096, 16),
		}),
	})

	stdout, stderr, err := run(t, backend, "server-types", "list")
	if err != nil {
		t.Fatal(err)
	}

	for _, want := range []string{"small", "large", "libvirt-local", "2 GB", "8 GB SSD"} {
		if !strings.Contains(stdout, want) {
			t.Errorf("want %q in the answer, got %q", want, stdout)
		}
	}
	if stderr != "" {
		t.Errorf("want nothing on stderr, got %q", stderr)
	}
}

func TestServerTypesListAnswersTheApiInJson(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/server-types": static([]api.ServerTypeResponse{aServerType("small", 2, 2048, 8)}),
	})

	stdout, _, err := run(t, backend, "server-types", "list", "--format", "json")
	if err != nil {
		t.Fatal(err)
	}

	var answer []api.ServerTypeResponse
	if err := json.Unmarshal([]byte(stdout), &answer); err != nil {
		t.Fatal(err)
	}
	if len(answer) != 1 || answer[0].Id != "id-of-small" {
		t.Errorf("the json should be the response of the api, got %q", stdout)
	}
}

// Three entities meet in `deployments get`, so each is named in full. Half a pair selects no
// rollout at all, which cobra cannot say across two pairs of flags.
func TestDeploymentGetNeedsTheWholePair(t *testing.T) {
	backend := newBackend(map[string]route{})

	if _, _, err := run(t, backend, "deployments", "get", "--service-name", "site"); err == nil {
		t.Error("a service without an environment should fail")
	}
	if _, _, err := run(t, backend, "deployments", "get", "--environment", "default"); err == nil {
		t.Error("an environment without a service should fail")
	}
	// the deployment's own resource id is the other way in, and takes neither of the pair
	if _, _, err := run(t, backend,
		"deployments", "get", "--resource-id", "aaaa11112222", "--environment", "default"); err == nil {
		t.Error("a resource id mixed with the pair should fail")
	}
	if _, _, err := run(t, backend,
		"deployments", "get", "--service-name", "site", "--service-resource-id", "aaaa"); err == nil {
		t.Error("naming the service twice should fail")
	}
}

// Either way of naming an entity reaches the same rollout, because what is matched is the id it
// resolved to and not the name that was typed.
func TestDeploymentGetTakesThePairByResourceID(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("site", "aaaabbbbcccc", "pages")},
			Total: 1,
		}),
		"/api/v1/environments": static([]api.EnvironmentResponse{anEnvironment("default", "ddddeeeeffff")}),
		"/api/v1/deployments": static(api.PagedResponseDeploymentResponse{
			Items: []api.DeploymentResponse{aDeployment("id-3", "cccc33334444", "site", "default", 3)},
			Total: 1,
		}),
		"/api/v1/deployments/id-3": static(aDeployment("id-3", "cccc33334444", "site", "default", 3)),
	})

	stdout, _, err := run(t, backend, "deployments", "get",
		"--service-resource-id", "aaaabbbbcccc", "--env-resource-id", "ddddeeeeffff")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(stdout, "cccc33334444") {
		t.Errorf("unexpected answer %q", stdout)
	}
}

func TestDeploymentListFiltersByTheEnvironmentItWasGiven(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/environments": static([]api.EnvironmentResponse{
			anEnvironment("default", "ddddeeeeffff"),
			anEnvironment("staging", "111122223333"),
		}),
		"/api/v1/deployments": static(api.PagedResponseDeploymentResponse{
			Items: []api.DeploymentResponse{
				aDeployment("id-1", "aaaa11112222", "site", "default", 1),
				aDeployment("id-2", "bbbb22223333", "site", "staging", 1),
			},
			Total: 2,
		}),
	})

	stdout, _, err := run(t, backend, "deployments", "list", "--env-resource-id", "111122223333")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(stdout, "bbbb22223333") {
		t.Errorf("the rollout into that environment should be kept, got %q", stdout)
	}
	if strings.Contains(stdout, "aaaa11112222") {
		t.Errorf("the rollout into another environment should be dropped, got %q", stdout)
	}
}

// Without a terminal the wait says its one line, exactly as it did before there was a spinner,
// so a build log gets a line rather than a reel of frames.
func TestWaitForSaysOneLineWithoutATerminal(t *testing.T) {
	var messages bytes.Buffer

	stop := waitFor(&messages, "installing tunnel access on server-1")
	stop()

	if got := messages.String(); got != "installing tunnel access on server-1...\n" {
		t.Errorf("unexpected message %q", got)
	}
	if strings.Contains(messages.String(), "\r") {
		t.Error("nothing should be rewritten where there is no terminal")
	}
}

// A caller ends the line where it has something to print, and still defers the stop for the
// paths that print nothing - so the stop is called twice and must not mind.
func TestWaitForStopsOnlyOnce(t *testing.T) {
	var messages bytes.Buffer

	stop := waitFor(&messages, "opening the tunnel")
	stop()
	stop()

	if lines := strings.Count(messages.String(), "\n"); lines != 1 {
		t.Errorf("want the line said once, got %q", messages.String())
	}
}

// A command run without a session says what to do about it, and says only that.
//
// The token source runs inside the bearer transport, so net/http wraps whatever it answers in
// a *url.Error carrying the whole request url. That url holds the query the command built,
// which is not something this repository prints, and it buries the one sentence worth reading.
func TestASignedOutCommandSaysToSignInAndNamesNoURL(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{Items: []api.ServiceResponse{}, Total: 0}),
	})

	_, _, err := runSignedOut(t, backend, "services", "list")
	if err == nil {
		t.Fatal("a command run without a session should fail")
	}

	message := err.Error()

	if !strings.Contains(message, "run `blcks-cli auth login`") {
		t.Errorf("the error should say what to do, got %q", message)
	}
	for _, forbidden := range []string{"http://", "?", "pageSize"} {
		if strings.Contains(message, forbidden) {
			t.Errorf("the error should not carry the request url, found %q in %q", forbidden, message)
		}
	}
}

// The same holds for the upload, which is the one call made by hand rather than through the
// generated client and so has an error path of its own.
func TestASignedOutUploadSaysToSignInAndNamesNoURL(t *testing.T) {
	backend := newBackend(map[string]route{
		"/api/v1/services": static(api.PagedResponseServiceResponse{
			Items: []api.ServiceResponse{aService("app", "aaaabbbbcccc", "java-spring")},
			Total: 1,
		}),
	})

	_, _, err := runSignedOut(t, backend,
		"java-spring", "upload-artifact", anArchive(t, "app.jar"), "--name", "app")
	if err == nil {
		t.Fatal("an upload without a session should fail")
	}

	message := err.Error()

	if !strings.Contains(message, "run `blcks-cli auth login`") {
		t.Errorf("the error should say what to do, got %q", message)
	}
	if strings.Contains(message, "http://") {
		t.Errorf("the error should not carry the request url, got %q", message)
	}
}

// The realm rotates refresh tokens: a refresh ends the token it used. The CLI must save the
// refresh token that the refresh gave, or the next refresh fails and the person signs in again.
func TestARefreshSavesTheRotatedRefreshToken(t *testing.T) {
	var issuer string
	backend := newBackend(map[string]route{
		"/.well-known/openid-configuration": func(url.Values) any {
			return map[string]string{
				"device_authorization_endpoint": issuer + "/device",
				"token_endpoint":                issuer + "/token",
			}
		},
		"/token": static(map[string]any{
			"access_token":  "the-new-access-token",
			"refresh_token": "the-new-refresh-token",
			"expires_in":    300,
		}),
		"/api/v1/services": static(api.PagedResponseServiceResponse{Items: []api.ServiceResponse{}, Total: 0}),
	})

	// the fake backend is the provider too
	dir := install(t, backend, false)
	env, err := resolveEnvironment("")
	if err != nil {
		t.Fatal(err)
	}
	issuer = env.APIURL

	previous := resolveEnvironment
	resolveEnvironment = func(string) (environment.Environment, error) {
		return environment.Environment{Name: env.Name, APIURL: env.APIURL, Issuer: issuer, ClientID: "blcks-cli"}, nil
	}
	t.Cleanup(func() { resolveEnvironment = previous })

	expired := config.Token{AccessToken: "the-old-access-token", RefreshToken: "the-old-refresh-token", Expires: time.Now().Add(-time.Hour)}
	if err := dir.SaveToken(env.APIURL, expired); err != nil {
		t.Fatal(err)
	}

	root := newRootCommand()
	root.SetOut(io.Discard)
	root.SetErr(io.Discard)
	root.SetArgs([]string{"services", "list", "--config-home", dir.Path()})
	if err := root.ExecuteContext(context.Background()); err != nil {
		t.Fatalf("the command should refresh and succeed, got %v", err)
	}

	if !strings.Contains(backend.bodies["/token"], "refresh_token=the-old-refresh-token") {
		t.Errorf("the refresh should use the stored refresh token, sent %q", backend.bodies["/token"])
	}

	stored, found, err := dir.Token(env.APIURL)
	if err != nil || !found {
		t.Fatalf("the token should still be stored, found=%v err=%v", found, err)
	}
	if stored.RefreshToken != "the-new-refresh-token" {
		t.Errorf("want the rotated refresh token stored, got %q", stored.RefreshToken)
	}
	if stored.AccessToken != "the-new-access-token" {
		t.Errorf("want the new access token stored, got %q", stored.AccessToken)
	}
}
