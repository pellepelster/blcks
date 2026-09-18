// Package client builds the generated API client.
//
// The generated code in internal/api is rewritten from the backend's OpenAPI spec by
// `mise run dev:generate`, so nothing hand-written may live there. This is where the
// pieces the spec does not describe are added: which host to talk to, and the bearer
// token every call carries.
package client

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"net/url"
	"strings"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
)

// TokenSource hands out the access token for the next request. It is called per request
// rather than once, so a refreshed token is picked up without rebuilding the client.
type TokenSource func() (string, error)

// AuthError says this machine has no session it can use for the installation being reached,
// and what to do about it.
//
// It is a type rather than a message because a [TokenSource] is called from inside
// http.RoundTrip, and net/http wraps whatever a transport answers in a *url.Error carrying
// the whole request url. [Error] finds this again and answers it alone, so what a person
// reads is the sentence telling them to sign in rather than the url it happened on.
type AuthError struct {
	// Message says what to do, which is nearly always to sign in again.
	Message string

	// Cause is what went wrong underneath, where there was one.
	Cause error
}

func (e *AuthError) Error() string {
	if e.Cause != nil {
		return e.Message + ": " + e.Cause.Error()
	}
	return e.Message
}

func (e *AuthError) Unwrap() error { return e.Cause }

// APIError is an answer the backend gave and refused with: the status, and what the body said.
//
// It is a type so the exit code can be chosen by the status - a 404 is "nothing named that",
// not a failure of the CLI - while what is printed stays the status line and the detail.
type APIError struct {
	// StatusCode is the HTTP status the backend answered with.
	StatusCode int

	// Status is the status line, such as "404 Not Found".
	Status string

	// Detail is what the body said, trimmed, or empty.
	Detail string
}

func (e *APIError) Error() string {
	if e.Detail != "" {
		return e.Status + ": " + e.Detail
	}
	return e.Status
}

// NotFound reports whether the backend answered that there is no such thing.
func (e *APIError) NotFound() bool { return e.StatusCode == http.StatusNotFound }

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
		if text := DetailText(apiErr.Body()); text != "" {
			detail = ": " + text
		}
	}

	if response != nil {
		if response.StatusCode == http.StatusUnauthorized {
			return &AuthError{Message: "not logged in, run `blcks-cli auth login`" + detail}
		}
		return &APIError{
			StatusCode: response.StatusCode,
			Status:     response.Status,
			Detail:     strings.TrimPrefix(detail, ": "),
		}
	}
	return fmt.Errorf("%w%s", TransportError(err), detail)
}

// TransportError says what went wrong when no response came back at all.
//
// net/http answers a *url.Error holding the whole request url, query string and all. Two
// things are wrong with printing that. A query string carries what the caller asked for, and
// this repository does not put one in its output. And it buries the sentence that says what
// to do: what a signed-out person needs to read is that they are signed out, not the url the
// CLI was about to call.
//
// So an [AuthError] raised by a [TokenSource] is answered alone, and anything else keeps the
// method and the path it failed on without the query.
func TransportError(err error) error {
	if err == nil {
		return nil
	}

	var authErr *AuthError
	if errors.As(err, &authErr) {
		return authErr
	}

	var urlErr *url.Error
	if errors.As(err, &urlErr) {
		return fmt.Errorf("%s %s: %w", urlErr.Op, withoutQuery(urlErr.URL), urlErr.Err)
	}
	return err
}

// withoutQuery is the url with everything a person named taken off it: the query, the
// fragment, and any credentials. What is left is the method and the path, which is what says
// which call failed.
//
// A url that cannot be parsed is named rather than printed, because the reason it will not
// parse is not known and half of it may be what must not be shown.
func withoutQuery(raw string) string {
	parsed, err := url.Parse(raw)
	if err != nil {
		return "the request url"
	}

	parsed.RawQuery = ""
	parsed.ForceQuery = false
	parsed.Fragment = ""
	parsed.RawFragment = ""
	parsed.User = nil
	return parsed.String()
}

// DetailText is what a person reads of the body of a refused request: the messages of the
// backend's ValidationErrorResponse, each after its field, the message or the error of any
// other JSON answer, a body that is not JSON as it is, and nothing for JSON it cannot read, so
// that raw JSON never reaches the terminal.
func DetailText(body []byte) string {
	trimmed := strings.TrimSpace(string(body))
	if trimmed == "" {
		return ""
	}

	var answer struct {
		Errors []struct {
			Field   string `json:"field"`
			Message string `json:"message"`
		} `json:"errors"`
		Message string `json:"message"`
		Error   string `json:"error"`
	}
	if err := json.Unmarshal([]byte(trimmed), &answer); err != nil {
		if strings.HasPrefix(trimmed, "{") || strings.HasPrefix(trimmed, "[") {
			return ""
		}
		return trimmed
	}

	var messages []string
	for _, e := range answer.Errors {
		switch {
		case e.Message == "":
		case e.Field == "":
			messages = append(messages, e.Message)
		default:
			messages = append(messages, e.Field+": "+e.Message)
		}
	}
	if len(messages) > 0 {
		return strings.Join(messages, "; ")
	}
	if answer.Message != "" {
		return answer.Message
	}
	return answer.Error
}
