package wgkey

import (
	"encoding/base64"
	"testing"
)

func TestGeneratePrivate(t *testing.T) {
	t.Run("clamps the key the way wireguard does", func(t *testing.T) {
		key, err := GeneratePrivate()
		if err != nil {
			t.Fatalf("unexpected error: %v", err)
		}

		if key[0]&7 != 0 {
			t.Errorf("the low three bits of byte 0 are set: %08b", key[0])
		}
		if key[31]&128 != 0 {
			t.Errorf("the high bit of byte 31 is set: %08b", key[31])
		}
		if key[31]&64 == 0 {
			t.Errorf("bit 6 of byte 31 is not set: %08b", key[31])
		}
	})

	t.Run("returns a different key each time", func(t *testing.T) {
		first, _ := GeneratePrivate()
		second, _ := GeneratePrivate()

		if first == second {
			t.Fatal("two generated keys are the same")
		}
	})
}

func TestPublicIsDerivedAndStable(t *testing.T) {
	key, err := GeneratePrivate()
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}

	public := key.Public()
	if public.IsZero() {
		t.Fatal("the public key is all zeroes")
	}
	if public == key {
		t.Fatal("the public key is the private key")
	}
	if public != key.Public() {
		t.Fatal("deriving the public key twice gave two answers")
	}
}

func TestParseRoundTrips(t *testing.T) {
	key, err := GeneratePrivate()
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}

	parsed, err := Parse(key.String())
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if parsed != key {
		t.Fatal("the key did not survive a base64 round trip")
	}
}

func TestHexIsWhatTheUapiTakes(t *testing.T) {
	key := Key{}
	key[0] = 0xab
	key[31] = 0x01

	got := key.Hex()
	if len(got) != Len*2 {
		t.Fatalf("hex is %d characters, want %d", len(got), Len*2)
	}
	if got[:2] != "ab" {
		t.Fatalf("hex starts with %q, want %q", got[:2], "ab")
	}
}

func TestParseRejectsRubbish(t *testing.T) {
	t.Run("that is not base64", func(t *testing.T) {
		if _, err := Parse("not a key"); err == nil {
			t.Fatal("expected an error")
		}
	})

	t.Run("that is the wrong length", func(t *testing.T) {
		if _, err := Parse(base64.StdEncoding.EncodeToString([]byte("short"))); err == nil {
			t.Fatal("expected an error")
		}
	})
}
