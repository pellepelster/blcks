// Package client builds the generated API client.
//
// The generated code in internal/api is rewritten from the backend's OpenAPI spec by
// `mise run dev:generate`, so nothing hand-written may live there. This is where the
// pieces the spec does not describe are added: which host to talk to, and the bearer
// token every call carries.
package client

import (
	"fmt"
	"net/http"
	"os"
	"strings"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
)

const DefaultAPIURL = "http://localhost:8080"

// TokenSource hands out the access token for the next request. It is called per request
// rather than once, so a refreshed token is picked up without rebuilding the client.
type TokenSource func() (string, error)

// APIURL resolves which backend to talk to: the flag if given, else $BLCKS_API_URL,
// else the local stack.
func APIURL(flag string) string {
	if flag != "" {
		return strings.TrimSuffix(flag, "/")
	}
	if fromEnv := os.Getenv("BLCKS_API_URL"); fromEnv != "" {
		return strings.TrimSuffix(fromEnv, "/")
	}
	return DefaultAPIURL
}

func New(apiURL string, token TokenSource) *api.APIClient {
	configuration := api.NewConfiguration()
	configuration.Servers = api.ServerConfigurations{{URL: strings.TrimSuffix(apiURL, "/")}}
	configuration.HTTPClient = &http.Client{
		Transport: &bearerTransport{base: http.DefaultTransport, token: token},
	}
	return api.NewAPIClient(configuration)
}

type bearerTransport struct {
	base  http.RoundTripper
	token TokenSource
}

func (t *bearerTransport) RoundTrip(request *http.Request) (*http.Response, error) {
	if t.token == nil {
		return t.base.RoundTrip(request)
	}

	token, err := t.token()
	if err != nil {
		return nil, err
	}
	if token == "" {
		return t.base.RoundTrip(request)
	}

	// A RoundTripper must not modify the request it is given.
	authorized := request.Clone(request.Context())
	authorized.Header.Set("Authorization", "Bearer "+token)
	return t.base.RoundTrip(authorized)
}

// Error turns what the generated client returns into something worth printing. Its
// GenericOpenAPIError carries the response body, which is where the backend says what
// was actually wrong, but its Error() is only the status line.
func Error(err error, response *http.Response) error {
	if err == nil {
		return nil
	}

	var detail string
	if apiErr, ok := err.(*api.GenericOpenAPIError); ok {
		if body := strings.TrimSpace(string(apiErr.Body())); body != "" {
			detail = ": " + body
		}
	}

	if response != nil {
		if response.StatusCode == http.StatusUnauthorized {
			return fmt.Errorf("not signed in, run `blcks login`%s", detail)
		}
		return fmt.Errorf("%s%s", response.Status, detail)
	}
	return fmt.Errorf("%w%s", err, detail)
}
