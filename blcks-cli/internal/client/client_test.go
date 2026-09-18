package client

import (
	"errors"
	"fmt"
	"net/url"
	"strings"
	"testing"
)

// A TokenSource is called from inside http.RoundTrip, so what it answers comes back wrapped in
// the url of the request it was about to sign. What the person has to read is the sentence,
// not the url.
func TestTransportErrorAnswersAnAuthErrorAlone(t *testing.T) {
	signedOut := &AuthError{Message: "not signed in to prod, run `blcks-cli auth login`"}

	wrapped := &url.Error{
		Op:  "Get",
		URL: "https://api.blcks.de/api/v1/services?page=0&pageSize=200",
		Err: signedOut,
	}

	answered := TransportError(wrapped)

	if answered.Error() != signedOut.Message {
		t.Errorf("the sentence should be answered alone, got %q", answered.Error())
	}
	if !errors.Is(answered, error(signedOut)) {
		t.Errorf("the auth error itself should be answered, got %#v", answered)
	}
}

// The query holds what the command asked for, which this repository does not print. The method
// and the path stay, because they are what says which call failed.
func TestTransportErrorKeepsThePathAndDropsTheQuery(t *testing.T) {
	refused := &url.Error{
		Op:  "Get",
		URL: "http://localhost:8080/api/v1/services?page=0&pageSize=200",
		Err: errors.New("dial tcp 127.0.0.1:8080: connect: connection refused"),
	}

	message := TransportError(refused).Error()

	if strings.Contains(message, "?") || strings.Contains(message, "pageSize") {
		t.Errorf("the query should not be printed, got %q", message)
	}
	if !strings.Contains(message, "http://localhost:8080/api/v1/services") {
		t.Errorf("the path should say which call failed, got %q", message)
	}
	if !strings.Contains(message, "connection refused") {
		t.Errorf("what went wrong should still be said, got %q", message)
	}
}

// Anything a url carries that a person named is taken off it, not only the query.
func TestTransportErrorDropsCredentialsAndTheFragment(t *testing.T) {
	wrapped := &url.Error{
		Op:  "Post",
		URL: "https://someone:a-secret@api.blcks.de/api/v1/services#somewhere",
		Err: errors.New("EOF"),
	}

	message := TransportError(wrapped).Error()

	for _, forbidden := range []string{"a-secret", "someone", "somewhere", "#"} {
		if strings.Contains(message, forbidden) {
			t.Errorf("%q should not be printed, got %q", forbidden, message)
		}
	}
}

// A url that will not parse is named rather than printed: the reason it will not parse is not
// known, and half of it may be what must not be shown.
func TestTransportErrorNamesAUrlItCannotParse(t *testing.T) {
	wrapped := &url.Error{
		Op:  "Get",
		URL: "://%%not-a-url?secret=a-secret",
		Err: errors.New("EOF"),
	}

	message := TransportError(wrapped).Error()

	if strings.Contains(message, "a-secret") {
		t.Errorf("an unparseable url should not be printed, got %q", message)
	}
	if !strings.Contains(message, "the request url") {
		t.Errorf("it should be named instead, got %q", message)
	}
}

// Only a *url.Error carries a url, so everything else is handed back as it came.
func TestTransportErrorHandsBackWhatItCannotImprove(t *testing.T) {
	if TransportError(nil) != nil {
		t.Error("no error should stay no error")
	}

	plain := errors.New("something else went wrong")
	if answered := TransportError(plain); !errors.Is(answered, plain) {
		t.Errorf("a plain error should be handed back, got %#v", answered)
	}
}

// The cause is kept, so a refresh that failed still says what the provider answered.
func TestAuthErrorSaysItsCauseAndUnwrapsToIt(t *testing.T) {
	cause := errors.New("invalid_grant")
	authErr := &AuthError{Message: "the session for prod could not be refreshed", Cause: cause}

	if !strings.Contains(authErr.Error(), "invalid_grant") {
		t.Errorf("the cause should be said, got %q", authErr.Error())
	}
	if !errors.Is(authErr, cause) {
		t.Error("the cause should be unwrapped to")
	}
}

// Error is what every command prints, so an auth error raised inside the transport has to
// survive the trip through it too.
func TestErrorAnswersAnAuthErrorRaisedInsideTheTransport(t *testing.T) {
	signedOut := &AuthError{Message: "not signed in to prod, run `blcks-cli auth login`"}
	wrapped := fmt.Errorf("sending the request: %w", &url.Error{
		Op:  "Get",
		URL: "https://api.blcks.de/api/v1/services?page=0&pageSize=200",
		Err: signedOut,
	})

	message := Error(wrapped, nil).Error()

	if message != signedOut.Message {
		t.Errorf("the sentence should be answered alone, got %q", message)
	}
}
