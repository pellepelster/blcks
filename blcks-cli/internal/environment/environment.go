// Package environment holds the blcks installations this CLI knows how to reach.
//
// The set is closed on purpose. A tunnel is opened with what the far side says, so where "the far
// side" is has to be a deliberate choice rather than whatever a variable happened to be left
// holding - and a name is something a person can read back and recognise, where a url is something
// they have to check character by character.
package environment

import (
	"fmt"
	"sort"
	"strings"
)

// Variable names the installation to reach: prod, test or local. It is the only way to choose one,
// so it sits beside the installations themselves rather than beside the command that reads it.
const Variable = "BLCKS_ENV"

// Environment is one installation: where its API answers and who signs its tokens.
type Environment struct {
	Name string
	// APIURL is the base url of the controller, without a trailing slash.
	APIURL string
	// Issuer is the OIDC issuer, which is where the device flow discovers its endpoints.
	Issuer string
	// ClientID is the public client this CLI signs in as.
	ClientID string
}

const (
	// Prod is what a person gets when they say nothing, because it is where their services are.
	Prod = "prod"

	Test = "test"

	// Local is the stack `mise run env:local:clean-start` brings up: the controller on 8080 and
	// keycloak on 8081.
	Local = "local"

	// Default is the environment of a CLI that was told nothing.
	Default = Prod

	clientID = "blcks-cli"
	realm    = "blcks"
)

var environments = map[string]Environment{
	Prod: {
		Name:     Prod,
		APIURL:   "https://api.blcks.de",
		Issuer:   "https://idp.blcks.de/realms/" + realm,
		ClientID: clientID,
	},
	Test: {
		Name:     Test,
		APIURL:   "https://api.blcks-test.de",
		Issuer:   "https://idp.blcks-test.de/realms/" + realm,
		ClientID: clientID,
	},
	Local: {
		Name:     Local,
		APIURL:   "http://localhost:8080",
		Issuer:   "http://localhost:8081/realms/" + realm,
		ClientID: clientID,
	},
}

// Resolve returns the environment [name] stands for. An empty name is [Default], so a CLI that was
// never configured reaches the installation a person's services actually run in.
func Resolve(name string) (Environment, error) {
	if strings.TrimSpace(name) == "" {
		return environments[Default], nil
	}

	environment, found := environments[strings.ToLower(strings.TrimSpace(name))]
	if !found {
		return Environment{}, fmt.Errorf("no environment %q, use one of: %s", name, strings.Join(Names(), ", "))
	}
	return environment, nil
}

// Names is every environment, sorted, as an error message or a help text lists them.
func Names() []string {
	names := make([]string, 0, len(environments))
	for name := range environments {
		names = append(names, name)
	}
	sort.Strings(names)
	return names
}
