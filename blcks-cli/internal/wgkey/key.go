// Package wgkey holds the curve25519 key pair a wireguard peer is identified by.
//
// wireguard-go carries keys as hex in its UAPI, while everything a human reads or
// writes - the config file, the API, wg(8) itself - uses base64. Both spellings are
// here so no caller has to know which one it needs.
package wgkey

import (
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"fmt"

	"golang.org/x/crypto/curve25519"
)

const Len = 32

type Key [Len]byte

// GeneratePrivate returns a new private key, clamped and ready to use.
func GeneratePrivate() (Key, error) {
	var key Key
	if _, err := rand.Read(key[:]); err != nil {
		return Key{}, fmt.Errorf("reading random bytes: %w", err)
	}
	clamp(&key)
	return key, nil
}

// clamp forces the bit pattern curve25519 requires of a scalar: the low three bits
// cleared so it is a multiple of the cofactor, and the high bits fixed so every key
// has the same length. wg(8) does this to a generated key too, so a key that skipped
// it would be one wireguard itself would never have produced.
func clamp(key *Key) {
	key[0] &= 248
	key[31] &= 127
	key[31] |= 64
}

// Public derives the public half. Only the public half is ever sent to the controller.
func (k Key) Public() Key {
	var public Key
	curve25519.ScalarBaseMult((*[Len]byte)(&public), (*[Len]byte)(&k))
	return public
}

// String is the base64 spelling, which is what wireguard configs and the API carry.
func (k Key) String() string { return base64.StdEncoding.EncodeToString(k[:]) }

// Hex is the spelling wireguard-go's UAPI takes.
func (k Key) Hex() string { return hex.EncodeToString(k[:]) }

func (k Key) IsZero() bool { return k == Key{} }

// Parse reads the base64 spelling.
func Parse(text string) (Key, error) {
	raw, err := base64.StdEncoding.DecodeString(text)
	if err != nil {
		return Key{}, fmt.Errorf("key is not base64: %w", err)
	}
	if len(raw) != Len {
		return Key{}, fmt.Errorf("key is %d bytes, want %d", len(raw), Len)
	}
	var key Key
	copy(key[:], raw)
	return key, nil
}
