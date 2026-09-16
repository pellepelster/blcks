package auth_test

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/pellepelster/blcks/blcks-cli/internal/auth"
)

// provider stands in for keycloak: it serves the discovery document, hands out a device
// code, and answers the token endpoint with whatever the test tells it to.
type provider struct {
	server     *httptest.Server
	tokenReply func(attempt int) (int, string)
	attempts   atomic.Int32
	// What the device authorization and the revocation were asked with.
	deviceForm url.Values
	revokeForm url.Values
}

func newProvider(t *testing.T) *provider {
	t.Helper()

	p := &provider{}
	mux := http.NewServeMux()

	mux.HandleFunc("/.well-known/openid-configuration", func(w http.ResponseWriter, _ *http.Request) {
		json.NewEncoder(w).Encode(map[string]string{
			"device_authorization_endpoint": p.server.URL + "/device",
			"token_endpoint":                p.server.URL + "/token",
			"revocation_endpoint":           p.server.URL + "/revoke",
		})
	})

	mux.HandleFunc("/revoke", func(w http.ResponseWriter, r *http.Request) {
		r.ParseForm()
		p.revokeForm = r.PostForm
		// RFC 7009: a revocation answers 200 with nothing to say.
		w.WriteHeader(http.StatusOK)
	})

	mux.HandleFunc("/device", func(w http.ResponseWriter, r *http.Request) {
		r.ParseForm()
		p.deviceForm = r.PostForm
		json.NewEncoder(w).Encode(map[string]any{
			"device_code":               "device-code",
			"user_code":                 "WXYZ-1234",
			"verification_uri":          "https://keycloak.example/device",
			"verification_uri_complete": "https://keycloak.example/device?user_code=WXYZ-1234",
			"expires_in":                600,
			// Seconds; the tests below rely on this being short enough to poll quickly.
			"interval": 1,
		})
	})

	mux.HandleFunc("/token", func(w http.ResponseWriter, _ *http.Request) {
		attempt := int(p.attempts.Add(1))
		status, body := p.tokenReply(attempt)
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(status)
		fmt.Fprint(w, body)
	})

	p.server = httptest.NewServer(mux)
	t.Cleanup(p.server.Close)
	return p
}

func (p *provider) config() auth.Config {
	return auth.Config{Issuer: p.server.URL, ClientID: "blcks-cli", HTTPClient: p.server.Client()}
}

func TestDiscover(t *testing.T) {
	t.Run("reads the endpoints out of the discovery document", func(t *testing.T) {
		p := newProvider(t)

		endpoints, err := auth.Discover(context.Background(), p.config())
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if !strings.HasSuffix(endpoints.DeviceAuthorization, "/device") {
			t.Fatalf("device endpoint is %q", endpoints.DeviceAuthorization)
		}
		if !strings.HasSuffix(endpoints.Token, "/token") {
			t.Fatalf("token endpoint is %q", endpoints.Token)
		}
	})

	t.Run("reports a provider that does not offer the device flow", func(t *testing.T) {
		server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
			json.NewEncoder(w).Encode(map[string]string{"token_endpoint": "https://example/token"})
		}))
		defer server.Close()

		_, err := auth.Discover(context.Background(), auth.Config{Issuer: server.URL, HTTPClient: server.Client()})
		if err == nil {
			t.Fatal("expected an error")
		}
	})
}

func TestAuthorize(t *testing.T) {
	p := newProvider(t)
	cfg := p.config()

	endpoints, err := auth.Discover(context.Background(), cfg)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}

	authorization, err := auth.Authorize(context.Background(), cfg, endpoints)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}

	if authorization.DeviceCode != "device-code" {
		t.Fatalf("device code is %q", authorization.DeviceCode)
	}
	if authorization.PollInterval() != time.Second {
		t.Fatalf("poll interval is %v, want the 1s the provider asked for", authorization.PollInterval())
	}
	// The complete url carries the code already, so it is the one worth showing.
	if !strings.Contains(authorization.URL(), "user_code=") {
		t.Fatalf("URL() is %q, want the one with the code in it", authorization.URL())
	}

	t.Run("asks for the scopes it was configured with", func(t *testing.T) {
		p := newProvider(t)
		cfg := p.config()
		cfg.Scopes = []string{"openid", "offline_access"}

		endpoints, err := auth.Discover(context.Background(), cfg)
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if _, err := auth.Authorize(context.Background(), cfg, endpoints); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		if got := p.deviceForm.Get("scope"); got != "openid offline_access" {
			t.Fatalf("scope is %q", got)
		}
	})
}

func TestRevoke(t *testing.T) {
	t.Run("posts the refresh token to the revocation endpoint", func(t *testing.T) {
		p := newProvider(t)
		cfg := p.config()

		endpoints, err := auth.Discover(context.Background(), cfg)
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if err := auth.Revoke(context.Background(), cfg, endpoints, "rt"); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		if got := p.revokeForm.Get("token"); got != "rt" {
			t.Fatalf("token is %q", got)
		}
		if got := p.revokeForm.Get("token_type_hint"); got != "refresh_token" {
			t.Fatalf("token_type_hint is %q", got)
		}
		if got := p.revokeForm.Get("client_id"); got != "blcks-cli" {
			t.Fatalf("client_id is %q", got)
		}
	})

	t.Run("does nothing against a provider that offers no revocation", func(t *testing.T) {
		p := newProvider(t)
		cfg := p.config()

		if err := auth.Revoke(context.Background(), cfg, auth.Endpoints{}, "rt"); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if p.revokeForm != nil {
			t.Fatalf("revoked anyway: %v", p.revokeForm)
		}
	})

	t.Run("reports a provider that refuses", func(t *testing.T) {
		server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
			w.WriteHeader(http.StatusBadRequest)
			fmt.Fprint(w, `{"error":"invalid_client"}`)
		}))
		defer server.Close()

		cfg := auth.Config{ClientID: "blcks-cli", HTTPClient: server.Client()}
		err := auth.Revoke(context.Background(), cfg, auth.Endpoints{Revocation: server.URL + "/revoke"}, "rt")
		if err == nil {
			t.Fatal("expected an error")
		}
		if !strings.Contains(err.Error(), "invalid_client") {
			t.Fatalf("error is %q", err)
		}
	})
}

func TestAwaitToken(t *testing.T) {
	t.Run("keeps polling while the user has not approved yet", func(t *testing.T) {
		p := newProvider(t)
		p.tokenReply = func(attempt int) (int, string) {
			if attempt < 3 {
				return http.StatusBadRequest, `{"error":"authorization_pending"}`
			}
			return http.StatusOK, `{"access_token":"at","refresh_token":"rt","expires_in":300}`
		}

		token := awaitWith(t, p)

		if token.AccessToken != "at" || token.RefreshToken != "rt" {
			t.Fatalf("got %+v", token)
		}
		if p.attempts.Load() != 3 {
			t.Fatalf("polled %d times, want 3", p.attempts.Load())
		}
	})

	t.Run("backs off when the provider says to slow down", func(t *testing.T) {
		p := newProvider(t)
		p.tokenReply = func(attempt int) (int, string) {
			if attempt == 1 {
				return http.StatusBadRequest, `{"error":"slow_down"}`
			}
			return http.StatusOK, `{"access_token":"at","expires_in":300}`
		}

		started := time.Now()
		token := awaitWith(t, p)

		if token.AccessToken != "at" {
			t.Fatalf("got %+v", token)
		}
		// One second for the first poll, then the interval grew by the default five.
		if elapsed := time.Since(started); elapsed < 6*time.Second {
			t.Fatalf("polled again after %v, want the interval to have grown", elapsed)
		}
	})

	t.Run("gives up when the sign-in is denied", func(t *testing.T) {
		p := newProvider(t)
		p.tokenReply = func(int) (int, string) {
			return http.StatusBadRequest, `{"error":"access_denied"}`
		}

		_, err := awaitErr(t, p)
		if err == nil {
			t.Fatal("expected an error")
		}
		if !strings.Contains(err.Error(), "denied") {
			t.Fatalf("error is %q", err)
		}
	})

	t.Run("gives up when the code expires", func(t *testing.T) {
		p := newProvider(t)
		p.tokenReply = func(int) (int, string) {
			return http.StatusBadRequest, `{"error":"expired_token"}`
		}

		_, err := awaitErr(t, p)
		if err == nil {
			t.Fatal("expected an error")
		}
		if !strings.Contains(err.Error(), "expired") {
			t.Fatalf("error is %q", err)
		}
	})

	t.Run("passes an unexpected provider error straight through", func(t *testing.T) {
		p := newProvider(t)
		p.tokenReply = func(int) (int, string) {
			return http.StatusBadRequest, `{"error":"invalid_client","error_description":"unknown client"}`
		}

		_, err := awaitErr(t, p)
		if err == nil {
			t.Fatal("expected an error")
		}
		if !strings.Contains(err.Error(), "invalid_client") {
			t.Fatalf("error is %q", err)
		}
	})
}

func TestRefresh(t *testing.T) {
	p := newProvider(t)
	p.tokenReply = func(int) (int, string) {
		return http.StatusOK, `{"access_token":"fresh","refresh_token":"rt2","expires_in":300}`
	}

	cfg := p.config()
	endpoints, err := auth.Discover(context.Background(), cfg)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}

	token, err := auth.Refresh(context.Background(), cfg, endpoints, "rt")
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if token.AccessToken != "fresh" {
		t.Fatalf("got %+v", token)
	}
}

func TestExpiry(t *testing.T) {
	now := time.Date(2026, 8, 31, 12, 0, 0, 0, time.UTC)

	t.Run("turns the provider's lifetime into an absolute time", func(t *testing.T) {
		got := auth.Token{ExpiresIn: 300}.Expiry(now)
		if want := now.Add(5 * time.Minute); !got.Equal(want) {
			t.Fatalf("got %v, want %v", got, want)
		}
	})

	t.Run("leaves a token that names no lifetime with no expiry", func(t *testing.T) {
		if got := (auth.Token{}).Expiry(now); !got.IsZero() {
			t.Fatalf("got %v, want the zero time", got)
		}
	})
}

func awaitWith(t *testing.T, p *provider) auth.Token {
	t.Helper()

	token, err := awaitErr(t, p)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	return token
}

func awaitErr(t *testing.T, p *provider) (auth.Token, error) {
	t.Helper()

	cfg := p.config()
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()

	endpoints, err := auth.Discover(ctx, cfg)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	authorization, err := auth.Authorize(ctx, cfg, endpoints)
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}

	return auth.AwaitToken(ctx, cfg, endpoints, authorization)
}
