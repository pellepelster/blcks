// Package ports picks which of a service's exported ports a connection forwards to.
//
// Which ports a service exports is the service manager's business, not the CLI's: the
// controller sends the list and this resolves the user's choice against it. The rules
// are deliberately strict about ambiguity - a tunnel silently pointed at the wrong port
// is the kind of mistake that only shows up much later.
package ports

import (
	"fmt"
	"sort"
	"strconv"
	"strings"
)

// Port is one port a service exports, as the controller's service manager named it.
type Port struct {
	Name        string `json:"name"`
	Port        int    `json:"port"`
	Title       string `json:"title"`
	Description string `json:"description"`
}

// Resolve returns the port to forward to.
//
// With one exported port the choice is made already and requested may be empty. With
// several, a name is required rather than guessed. A requested value that is all digits
// is also matched against the port numbers, because "--port 5432" is what people type
// even when the port is named "postgresql".
func Resolve(available []Port, requested string, serviceType string) (Port, error) {
	if len(available) == 0 {
		return Port{}, fmt.Errorf("service type %q exports no ports to connect to", serviceType)
	}

	if requested == "" {
		if len(available) == 1 {
			return available[0], nil
		}
		return Port{}, fmt.Errorf(
			"service type %q exports %d ports, pick one with --port: %s",
			serviceType, len(available), Names(available))
	}

	for _, port := range available {
		if port.Name == requested {
			return port, nil
		}
	}

	if number, err := strconv.Atoi(requested); err == nil {
		for _, port := range available {
			if port.Port == number {
				return port, nil
			}
		}
	}

	return Port{}, fmt.Errorf("no port %q on service type %q, available: %s", requested, serviceType, Names(available))
}

// Names lists the ports the way an error message shows them, sorted so the same set
// always reads the same way.
func Names(available []Port) string {
	names := make([]string, 0, len(available))
	for _, port := range available {
		names = append(names, fmt.Sprintf("%s (%d)", port.Name, port.Port))
	}
	sort.Strings(names)
	return strings.Join(names, ", ")
}
