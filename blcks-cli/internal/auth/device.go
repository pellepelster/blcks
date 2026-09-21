// Package auth signs the CLI in with the OAuth 2.0 device authorization grant
// (RFC 8628).
//
// The device grant is the flow for a program with no browser of its own: it asks the
// provider for a code, prints it, and polls while the user approves it in whatever
// browser they happen to have. Nothing here handles a password, and no client secret is
// needed, which is what lets the CLI ship as a public client.
package auth

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

const (
	deviceGrantType  = "urn:ietf:params:oauth:grant-type:device_code"
	refreshGrantType = "refresh_token"

	// What the provider asks for when it does not say.
	defaultPollInterval = 5 * time.Second
)

type Config struct {
	Issuer   string
	ClientID string
	Scopes   []string
	// HTTPClient is swapped out by tests; nil uses the default.
	HTTPClient *http.Client
}

func (c Config) httpClient() *http.Client {
	if c.HTTPClient != nil {
		return c.HTTPClient
	}
	return http.DefaultClient
}

// Endpoints are the ones the device grant and the sign-out need, as the provider's
// discovery document names them. Reading them rather than building them by hand keeps
// this working against any OIDC provider, and against a keycloak that moves its paths.
type Endpoints struct {
	DeviceAuthorization string `json:"device_authorization_endpoint"`
	Token               string `json:"token_endpoint"`
	// Revocation (RFC 7009) is optional in a discovery document; empty means the
	// provider offers none, and a sign-out then only forgets the session locally.
	Revocation string `json:"revocation_endpoint"`
}

func Discover(ctx context.Context, cfg Config) (Endpoints, error) {
	discoveryURL := strings.TrimSuffix(cfg.Issuer, "/") + "/.well-known/openid-configuration"

	request, err := http.NewRequestWithContext(ctx, http.MethodGet, discoveryURL, nil)
	if err != nil {
		return Endpoints{}, err
	}

	response, err := cfg.httpClient().Do(request)
	if err != nil {
		return Endpoints{}, fmt.Errorf("reading %s: %w", discoveryURL, err)
	}
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		return Endpoints{}, fmt.Errorf("%s answered %s", discoveryURL, response.Status)
	}

	var endpoints Endpoints
	if err := json.NewDecoder(response.Body).Decode(&endpoints); err != nil {
		return Endpoints{}, fmt.Errorf("decoding %s: %w", discoveryURL, err)
	}
	if endpoints.DeviceAuthorization == "" {
		return Endpoints{}, fmt.Errorf("%s advertises no device authorization endpoint", cfg.Issuer)
	}
	return endpoints, nil
}

// Authorization is what the user has to act on: a code, and where to type it.
type Authorization struct {
	DeviceCode              string `json:"device_code"`
	UserCode                string `json:"user_code"`
	VerificationURI         string `json:"verification_uri"`
	VerificationURIComplete string `json:"verification_uri_complete"`
	ExpiresIn               int    `json:"expires_in"`
	Interval                int    `json:"interval"`
}

// PollInterval is how long to wait between polls, honouring what the provider asked for.
func (a Authorization) PollInterval() time.Duration {
	if a.Interval > 0 {
		return time.Duration(a.Interval) * time.Second
	}
	return defaultPollInterval
}

// URL is what to show the user: the one with the code already in it when the provider
// offers it, so approving is a click rather than a transcription.
func (a Authorization) URL() string {
	if a.VerificationURIComplete != "" {
		return a.VerificationURIComplete
	}
	return a.VerificationURI
}

func Authorize(ctx context.Context, cfg Config, endpoints Endpoints) (Authorization, error) {
	form := url.Values{}
	form.Set("client_id", cfg.ClientID)
	if len(cfg.Scopes) > 0 {
		form.Set("scope", strings.Join(cfg.Scopes, " "))
	}

	var authorization Authorization
	if err := postForm(ctx, cfg, endpoints.DeviceAuthorization, form, &authorization); err != nil {
		return Authorization{}, err
	}
	if authorization.DeviceCode == "" {
		return Authorization{}, fmt.Errorf("the login service returned no device code")
	}
	return authorization, nil
}

// Token is what a completed sign-in yields.
type Token struct {
	AccessToken  string `json:"access_token"`
	RefreshToken string `json:"refresh_token"`
	ExpiresIn    int    `json:"expires_in"`
}

// Expiry turns the provider's relative lifetime into the absolute one worth storing.
func (t Token) Expiry(now time.Time) time.Time {
	if t.ExpiresIn <= 0 {
		return time.Time{}
	}
	return now.Add(time.Duration(t.ExpiresIn) * time.Second)
}

// AwaitToken polls until the user approves, the code expires, or ctx ends.
//
// Two of the provider's errors are not failures: authorization_pending means the user
// has not finished yet, and slow_down means the polling was too eager and the interval
// has to grow. Everything else ends the wait.
func AwaitToken(ctx context.Context, cfg Config, endpoints Endpoints, authorization Authorization) (Token, error) {
	interval := authorization.PollInterval()

	deadline := time.Now().Add(time.Duration(authorization.ExpiresIn) * time.Second)
	if authorization.ExpiresIn <= 0 {
		deadline = time.Now().Add(10 * time.Minute)
	}

	form := url.Values{}
	form.Set("grant_type", deviceGrantType)
	form.Set("device_code", authorization.DeviceCode)
	form.Set("client_id", cfg.ClientID)

	for {
		select {
		case <-ctx.Done():
			return Token{}, ctx.Err()
		case <-time.After(interval):
		}

		if time.Now().After(deadline) {
			return Token{}, fmt.Errorf("the code expired before it was approved, run `blcks-cli auth login` again")
		}

		var token Token
		err := postForm(ctx, cfg, endpoints.Token, form, &token)
		if err == nil {
			return token, nil
		}

		var oauthErr *Error
		if !asOAuthError(err, &oauthErr) {
			return Token{}, err
		}

		switch oauthErr.Code {
		case "authorization_pending":
		case "slow_down":
			interval += defaultPollInterval
		case "expired_token":
			return Token{}, fmt.Errorf("the code expired before it was approved, run `blcks-cli auth login` again")
		case "access_denied":
			return Token{}, fmt.Errorf("the login was denied; run `blcks-cli auth login` to try again")
		default:
			return Token{}, oauthErr
		}
	}
}

// Refresh trades a refresh token for a new access token.
func Refresh(ctx context.Context, cfg Config, endpoints Endpoints, refreshToken string) (Token, error) {
	form := url.Values{}
	form.Set("grant_type", refreshGrantType)
	form.Set("refresh_token", refreshToken)
	form.Set("client_id", cfg.ClientID)

	var token Token
	if err := postForm(ctx, cfg, endpoints.Token, form, &token); err != nil {
		return Token{}, err
	}
	return token, nil
}

// Revoke ends the session behind a refresh token at the provider (RFC 7009), so that a
// sign-out is more than forgetting the token: an offline session outlives the browser's
// and would otherwise stay open until it idles out. A provider that advertises no
// revocation endpoint is left alone.
func Revoke(ctx context.Context, cfg Config, endpoints Endpoints, refreshToken string) error {
	if endpoints.Revocation == "" {
		return nil
	}

	form := url.Values{}
	form.Set("token", refreshToken)
	form.Set("token_type_hint", "refresh_token")
	form.Set("client_id", cfg.ClientID)

	return postForm(ctx, cfg, endpoints.Revocation, form, nil)
}

// Error is what the provider says went wrong, in the shape RFC 6749 defines.
type Error struct {
	Code        string `json:"error"`
	Description string `json:"error_description"`
}

func (e *Error) Error() string {
	if e.Description != "" {
		return e.Code + ": " + e.Description
	}
	return e.Code
}

func asOAuthError(err error, target **Error) bool {
	oauthErr, ok := err.(*Error)
	if ok {
		*target = oauthErr
	}
	return ok
}

func postForm(ctx context.Context, cfg Config, endpoint string, form url.Values, into any) error {
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, endpoint, strings.NewReader(form.Encode()))
	if err != nil {
		return err
	}
	request.Header.Set("Content-Type", "application/x-www-form-urlencoded")

	response, err := cfg.httpClient().Do(request)
	if err != nil {
		return fmt.Errorf("calling %s: %w", endpoint, err)
	}
	defer response.Body.Close()

	body, err := io.ReadAll(response.Body)
	if err != nil {
		return fmt.Errorf("reading the answer from %s: %w", endpoint, err)
	}

	if response.StatusCode >= http.StatusBadRequest {
		oauthErr := &Error{}
		if json.Unmarshal(body, oauthErr) == nil && oauthErr.Code != "" {
			return oauthErr
		}
		return fmt.Errorf("%s answered %s: %s", endpoint, response.Status, strings.TrimSpace(string(body)))
	}

	// A revocation answers with an empty body, and nil says the caller wants nothing back.
	if into == nil {
		return nil
	}
	if err := json.Unmarshal(body, into); err != nil {
		return fmt.Errorf("decoding the answer from %s: %w", endpoint, err)
	}
	return nil
}
