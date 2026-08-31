// Package config holds what the CLI keeps between runs: this device's wireguard key
// and the tokens it signed in with.
//
// The device key is generated here on first use and never leaves the machine - only its
// public half is ever sent. That is what makes a device its own peer, and it is why two
// machines must not share this directory: two peers on one key confuse the server's
// endpoint tracking and neither connection works reliably.
package config

import (
	"encoding/json"
	"fmt"
	"os"
	"os/user"
	"path/filepath"
	"strings"
	"time"

	"github.com/pellepelster/blcks/blcks-cli/internal/wgkey"
)

const (
	dirPermissions  = 0o700
	filePermissions = 0o600

	deviceKeyFile = "device.key"
	tokensFile    = "tokens.json"
)

type Dir struct{ path string }

// Default is $BLCKS_CONFIG_HOME, else $XDG_CONFIG_HOME/blcks, else ~/.config/blcks.
func Default() (*Dir, error) {
	if override := os.Getenv("BLCKS_CONFIG_HOME"); override != "" {
		return &Dir{path: override}, nil
	}

	base := os.Getenv("XDG_CONFIG_HOME")
	if base == "" {
		home, err := os.UserHomeDir()
		if err != nil {
			return nil, fmt.Errorf("finding the home directory: %w", err)
		}
		base = filepath.Join(home, ".config")
	}

	return &Dir{path: filepath.Join(base, "blcks")}, nil
}

func At(path string) *Dir { return &Dir{path: path} }

func (d *Dir) Path() string { return d.path }

func (d *Dir) ensure() error {
	if err := os.MkdirAll(d.path, dirPermissions); err != nil {
		return fmt.Errorf("creating %s: %w", d.path, err)
	}
	return nil
}

// DeviceKey returns this device's private key, generating and storing it the first time
// it is asked for. The second return value says whether this call created it, which is
// what the CLI reports as a new device being enrolled.
func (d *Dir) DeviceKey() (wgkey.Key, bool, error) {
	path := filepath.Join(d.path, deviceKeyFile)

	switch stored, err := os.ReadFile(path); {
	case err == nil:
		key, parseErr := wgkey.Parse(trimNewline(string(stored)))
		if parseErr != nil {
			return wgkey.Key{}, false, fmt.Errorf("%s does not hold a wireguard key: %w", path, parseErr)
		}
		return key, false, nil
	case !os.IsNotExist(err):
		return wgkey.Key{}, false, fmt.Errorf("reading %s: %w", path, err)
	}

	key, err := wgkey.GeneratePrivate()
	if err != nil {
		return wgkey.Key{}, false, err
	}
	if err := d.ensure(); err != nil {
		return wgkey.Key{}, false, err
	}
	if err := os.WriteFile(path, []byte(key.String()+"\n"), filePermissions); err != nil {
		return wgkey.Key{}, false, fmt.Errorf("writing %s: %w", path, err)
	}

	return key, true, nil
}

// Token is one signed-in session, as the OIDC provider issued it.
type Token struct {
	AccessToken  string    `json:"accessToken"`
	RefreshToken string    `json:"refreshToken,omitempty"`
	Expires      time.Time `json:"expires"`
}

// Expired reports whether the access token is spent. The minute of leeway keeps a token
// that expires mid-request from being used at all.
func (t Token) Expired() bool {
	return t.Expires.IsZero() || time.Now().Add(time.Minute).After(t.Expires)
}

// Tokens are kept per API url, so a laptop signed in to both the local stack and a
// deployed one does not sign out of one by using the other.
func (d *Dir) Token(apiURL string) (Token, bool, error) {
	tokens, err := d.readTokens()
	if err != nil {
		return Token{}, false, err
	}
	token, found := tokens[apiURL]
	return token, found, nil
}

func (d *Dir) SaveToken(apiURL string, token Token) error {
	tokens, err := d.readTokens()
	if err != nil {
		return err
	}
	tokens[apiURL] = token
	return d.writeTokens(tokens)
}

func (d *Dir) DeleteToken(apiURL string) error {
	tokens, err := d.readTokens()
	if err != nil {
		return err
	}
	delete(tokens, apiURL)
	return d.writeTokens(tokens)
}

func (d *Dir) readTokens() (map[string]Token, error) {
	path := filepath.Join(d.path, tokensFile)

	stored, err := os.ReadFile(path)
	if os.IsNotExist(err) {
		return map[string]Token{}, nil
	}
	if err != nil {
		return nil, fmt.Errorf("reading %s: %w", path, err)
	}

	tokens := map[string]Token{}
	if err := json.Unmarshal(stored, &tokens); err != nil {
		// A corrupt file is not worth failing over: signing in again rewrites it.
		return map[string]Token{}, nil
	}
	return tokens, nil
}

func (d *Dir) writeTokens(tokens map[string]Token) error {
	if err := d.ensure(); err != nil {
		return err
	}

	encoded, err := json.MarshalIndent(tokens, "", "  ")
	if err != nil {
		return fmt.Errorf("encoding the tokens: %w", err)
	}

	path := filepath.Join(d.path, tokensFile)
	if err := os.WriteFile(path, append(encoded, '\n'), filePermissions); err != nil {
		return fmt.Errorf("writing %s: %w", path, err)
	}
	return nil
}

// DeviceName is what this machine is called in the device list, unless the user names it.
//
// The login and the host it runs on is what makes one machine recognisable among a tenant's
// others. It is sanitized rather than sent as it comes: an entity name in blcks is constrained
// because names appear verbatim in permission strings, so the "@" of the obvious user@host is not
// allowed and would be refused at the far end.
func DeviceName() string {
	host, err := os.Hostname()
	if err != nil || host == "" {
		host = "unknown"
	}

	name := host
	if current, err := user.Current(); err == nil && current.Username != "" {
		name = current.Username + "-" + host
	}
	return SanitizeName(name)
}

// maxNameLength is what an entity name allows.
const maxNameLength = 255

// SanitizeName turns text into something the API accepts as an entity name: it must start with a
// letter or digit and hold only letters, digits, dots, dashes and underscores.
func SanitizeName(text string) string {
	var name strings.Builder

	for _, character := range text {
		switch {
		case character >= 'a' && character <= 'z',
			character >= 'A' && character <= 'Z',
			character >= '0' && character <= '9',
			character == '.', character == '-', character == '_':
			name.WriteRune(character)
		default:
			name.WriteRune('-')
		}
	}

	// A leading dot, dash or underscore is not allowed either, and trimming is friendlier than
	// prefixing something the user never typed.
	sanitized := strings.TrimLeft(name.String(), "._-")
	if sanitized == "" {
		return "device"
	}
	if len(sanitized) > maxNameLength {
		sanitized = sanitized[:maxNameLength]
	}
	return sanitized
}

func trimNewline(text string) string {
	for len(text) > 0 && (text[len(text)-1] == '\n' || text[len(text)-1] == '\r') {
		text = text[:len(text)-1]
	}
	return text
}
