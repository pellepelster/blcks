package config_test

import (
	"os"
	"path/filepath"
	"testing"
	"time"

	"github.com/pellepelster/blcks/blcks-cli/internal/config"
)

func TestDeviceKey(t *testing.T) {
	t.Run("is generated on first use and kept afterwards", func(t *testing.T) {
		dir := config.At(t.TempDir())

		first, created, err := dir.DeviceKey()
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if !created {
			t.Fatal("the first call did not report creating the key")
		}

		second, created, err := dir.DeviceKey()
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if created {
			t.Fatal("the second call reported creating the key again")
		}
		if first != second {
			t.Fatal("the key changed between calls, which would enrol a second device")
		}
	})

	t.Run("is readable only by its owner", func(t *testing.T) {
		path := t.TempDir()
		dir := config.At(path)

		if _, _, err := dir.DeviceKey(); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		info, err := os.Stat(filepath.Join(path, "device.key"))
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if mode := info.Mode().Perm(); mode != 0o600 {
			t.Fatalf("device.key is %o, want 600", mode)
		}
	})

	t.Run("reports a file that does not hold a key", func(t *testing.T) {
		path := t.TempDir()
		if err := os.WriteFile(filepath.Join(path, "device.key"), []byte("nonsense"), 0o600); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		if _, _, err := config.At(path).DeviceKey(); err == nil {
			t.Fatal("expected an error")
		}
	})
}

func TestTokens(t *testing.T) {
	t.Run("are kept per api url", func(t *testing.T) {
		dir := config.At(t.TempDir())

		local := config.Token{AccessToken: "local", Expires: time.Now().Add(time.Hour)}
		deployed := config.Token{AccessToken: "deployed", Expires: time.Now().Add(time.Hour)}

		if err := dir.SaveToken("http://localhost:8080", local); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if err := dir.SaveToken("https://api.blcks.io", deployed); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		got, found, err := dir.Token("http://localhost:8080")
		if err != nil || !found {
			t.Fatalf("the local token was not found: %v", err)
		}
		if got.AccessToken != "local" {
			t.Fatalf("got %q, want %q", got.AccessToken, "local")
		}
	})

	t.Run("report nothing stored when there is none", func(t *testing.T) {
		_, found, err := config.At(t.TempDir()).Token("http://localhost:8080")
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}
		if found {
			t.Fatal("a token was reported where none was stored")
		}
	})

	t.Run("are forgotten one url at a time", func(t *testing.T) {
		dir := config.At(t.TempDir())

		dir.SaveToken("http://localhost:8080", config.Token{AccessToken: "local"})
		dir.SaveToken("https://api.blcks.io", config.Token{AccessToken: "deployed"})

		if err := dir.DeleteToken("http://localhost:8080"); err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		if _, found, _ := dir.Token("http://localhost:8080"); found {
			t.Fatal("the deleted token is still there")
		}
		if _, found, _ := dir.Token("https://api.blcks.io"); !found {
			t.Fatal("deleting one token forgot the other")
		}
	})
}

func TestTokenExpiry(t *testing.T) {
	cases := []struct {
		name    string
		token   config.Token
		expired bool
	}{
		{"a token good for an hour", config.Token{Expires: time.Now().Add(time.Hour)}, false},
		{"a token already past its time", config.Token{Expires: time.Now().Add(-time.Minute)}, true},
		{"a token expiring within the leeway", config.Token{Expires: time.Now().Add(30 * time.Second)}, true},
		{"a token with no expiry at all", config.Token{}, true},
	}

	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			if got := testCase.token.Expired(); got != testCase.expired {
				t.Fatalf("Expired() is %v, want %v", got, testCase.expired)
			}
		})
	}
}

func TestSanitizeName(t *testing.T) {
	// The API constrains an entity name because names appear verbatim in permission strings,
	// so the obvious user@host has to be turned into something it will accept.
	cases := []struct {
		in   string
		want string
	}{
		{"pelle@laptop", "pelle-laptop"},
		{"pelle-laptop", "pelle-laptop"},
		{"host.example.com", "host.example.com"},
		{"under_score", "under_score"},
		{"-leading-dash", "leading-dash"},
		{"...", "device"},
		{"", "device"},
		{"space and slash/", "space-and-slash-"},
	}

	for _, testCase := range cases {
		t.Run(testCase.in, func(t *testing.T) {
			if got := config.SanitizeName(testCase.in); got != testCase.want {
				t.Fatalf("SanitizeName(%q) is %q, want %q", testCase.in, got, testCase.want)
			}
		})
	}
}

func TestDeviceNameIsAcceptable(t *testing.T) {
	name := config.DeviceName()

	if name == "" {
		t.Fatal("the device name is empty")
	}
	for _, character := range name {
		valid := character == '.' || character == '-' || character == '_' ||
			(character >= 'a' && character <= 'z') ||
			(character >= 'A' && character <= 'Z') ||
			(character >= '0' && character <= '9')
		if !valid {
			t.Fatalf("device name %q holds %q, which an entity name does not allow", name, character)
		}
	}
}
