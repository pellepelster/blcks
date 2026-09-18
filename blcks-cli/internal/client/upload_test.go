package client

import (
	"errors"
	"net/http"
	"strings"
	"testing"
)

// A refused session on an upload is an AuthError like on every other call, so the CLI exits
// with ExitSignedOut (3) and not with a plain failure (1).
func TestUploadErrorOnARefusedSessionIsAnAuthError(t *testing.T) {
	err := uploadError(&http.Response{StatusCode: http.StatusUnauthorized, Status: "401 Unauthorized"}, nil)

	var authErr *AuthError
	if !errors.As(err, &authErr) {
		t.Fatalf("want an AuthError, got %T: %v", err, err)
	}
	if !strings.Contains(authErr.Message, "blcks-cli auth login") {
		t.Errorf("the message should say how to log in again, got %q", authErr.Message)
	}
}

// Any other refusal keeps the reason the backend gave, which is what the person acts on.
func TestUploadErrorKeepsTheReasonOfARefusal(t *testing.T) {
	err := uploadError(&http.Response{StatusCode: http.StatusBadRequest, Status: "400 Bad Request"}, []byte("the file is empty"))

	var authErr *AuthError
	if errors.As(err, &authErr) {
		t.Fatalf("a refused upload is not a refused session: %v", err)
	}
	if !strings.Contains(err.Error(), "the file is empty") {
		t.Errorf("want the reason of the backend, got %q", err.Error())
	}
}
