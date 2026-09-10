package cli

import (
	"context"
	"fmt"
	"io"
	"net/netip"
	"strings"
	"time"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
	"github.com/pellepelster/blcks/blcks-cli/internal/forward"
	"github.com/pellepelster/blcks/blcks-cli/internal/ports"
	"github.com/pellepelster/blcks/blcks-cli/internal/tunnel"
	"github.com/pellepelster/blcks/blcks-cli/internal/wgkey"
)

const (
	// statusReady means the peer is installed on the machine and the tunnel can be opened.
	statusReady = "ready"

	// How long to wait for the peer to be installed on the server. Installing it is an
	// ansible run, which is why this is minutes rather than seconds.
	peerInstallTimeout  = 5 * time.Minute
	peerInstallInterval = 3 * time.Second

	// Long enough for a handshake across a slow path, short enough to report a tunnel
	// that is never coming up rather than hanging.
	probeTimeout     = 15 * time.Second
	handshakeTimeout = 2 * time.Second

	// How many services one page of the name lookup asks for. The largest the backend serves, so
	// the walk over the pages is one request for all but the largest tenants.
	servicePageSize = 200
)

type connectOptions struct {
	environment string
	port        string
	localPort   int
	localHost   string
	deviceName  string
}

func newConnectCommand(opts *options) *cobra.Command {
	connectOpts := &connectOptions{}

	command := &cobra.Command{
		Use:   "connect <service>",
		Short: "Forward a local port to a service",
		Long: "Opens a local port that reaches a service on its own machine, through a\n" +
			"wireguard tunnel this process runs. The first connection to a service also\n" +
			"installs this device on its machine, which takes a moment; later ones do not.",
		Args: cobra.ExactArgs(1),
		RunE: func(cmd *cobra.Command, args []string) error {
			return runConnect(cmd, opts, connectOpts, args[0])
		},
	}

	flags := command.Flags()
	flags.StringVarP(&connectOpts.environment, "environment", "e", "", "Environment the service runs in (only needed when it runs in more than one)")
	flags.StringVar(&connectOpts.port, "port", "", "Which exported port to forward, by name (only needed when the service exports more than one)")
	flags.IntVar(&connectOpts.localPort, "local-port", 0, "Local port to listen on (default the service's own port, else a free one)")
	flags.StringVar(&connectOpts.localHost, "local-host", "127.0.0.1", "Local address to listen on")
	flags.StringVar(&connectOpts.deviceName, "device-name", "", "How this machine is named in the device list (default user-hostname)")

	return command
}

func runConnect(cmd *cobra.Command, opts *options, connectOpts *connectOptions, serviceName string) error {
	ctx := cmd.Context()
	out := cmd.OutOrStdout()

	session, err := newSession(opts)
	if err != nil {
		return err
	}

	deviceKey, created, err := session.dir.DeviceKey()
	if err != nil {
		return err
	}
	if created {
		fmt.Fprintf(out, "generated a device key in %s\n", session.dir.Path())
	}

	service, err := resolveService(ctx, session, serviceName)
	if err != nil {
		return err
	}

	deviceName := connectOpts.deviceName
	if deviceName == "" {
		deviceName = config.DeviceName()
	}

	request := api.ConnectRequest{PublicKey: deviceKey.Public().String(), DeviceName: deviceName}
	if connectOpts.environment != "" {
		request.Environment = &connectOpts.environment
	}

	access, err := awaitAccess(ctx, out, session, service.Id, request)
	if err != nil {
		return err
	}

	target, err := ports.Resolve(exportedPorts(access), connectOpts.port, access.ServiceType)
	if err != nil {
		return err
	}

	return serve(ctx, out, opts, connectOpts, deviceKey, access, target, service.Name)
}

// resolveService turns the name a person typed into the id the API is keyed by. The
// lookup belongs here rather than in the backend: the API addresses an entity by id,
// and a CLI is one of the few places a human types a name.
func resolveService(ctx context.Context, session *session, name string) (api.ServiceResponse, error) {
	var known []string

	// The services endpoint answers a page, so the pages are walked until the name is found or
	// there are none left. A name is unique among a tenant's services, so the walk stops at the
	// first match; the names collected along the way are what an unknown name is reported against.
	for page := int32(0); ; page++ {
		answer, httpResponse, err := session.api(ctx).ServicesControllerAPI.
			ListServices(ctx).
			Page(page).
			PageSize(servicePageSize).
			Execute()
		if err != nil {
			return api.ServiceResponse{}, client.Error(err, httpResponse)
		}

		for _, service := range answer.Items {
			if service.Name == name {
				return service, nil
			}
			known = append(known, service.Name)
		}

		// A short page is the last one, and so is a full page that reaches the total. Both are
		// checked, so a list that shrinks between two reads still ends the walk.
		if len(answer.Items) < int(servicePageSize) || int64(len(known)) >= answer.Total {
			break
		}
	}

	if len(known) == 0 {
		return api.ServiceResponse{}, fmt.Errorf("no service %q, and this tenant has none", name)
	}
	return api.ServiceResponse{}, fmt.Errorf("no service %q, available: %s", name, strings.Join(known, ", "))
}

// exportedPorts is what the service manager on the far side said this service exports.
func exportedPorts(access *api.ConnectResponse) []ports.Port {
	exported := make([]ports.Port, 0, len(access.Ports))
	for _, port := range access.Ports {
		exported = append(exported, ports.Port{
			Name:        port.Name,
			Port:        int(port.Port),
			Title:       port.Title,
			Description: port.Description,
		})
	}
	return exported
}

// awaitAccess asks for access and waits while the peer is installed on the server.
//
// The same call is what enrols the device and what asks again afterwards: it is idempotent,
// so repeating it is the way to wait rather than a second endpoint.
func awaitAccess(
	ctx context.Context,
	out io.Writer,
	session *session,
	serviceID string,
	request api.ConnectRequest,
) (*api.ConnectResponse, error) {
	ask := func() (*api.ConnectResponse, error) {
		access, httpResponse, err := session.api(ctx).ConnectControllerAPI.
			ConnectToService(ctx, serviceID).
			ConnectRequest(request).
			Execute()
		if err != nil {
			return nil, client.Error(err, httpResponse)
		}
		return access, nil
	}

	access, err := ask()
	if err != nil {
		return nil, err
	}
	if access.Status == statusReady {
		return access, nil
	}

	fmt.Fprintf(out, "installing tunnel access on %s, this takes a moment...\n", access.Server)

	deadline := time.Now().Add(peerInstallTimeout)
	for {
		select {
		case <-ctx.Done():
			return nil, ctx.Err()
		case <-time.After(peerInstallInterval):
		}

		access, err = ask()
		if err != nil {
			return nil, err
		}
		if access.Status == statusReady {
			return access, nil
		}
		if time.Now().After(deadline) {
			return nil, fmt.Errorf(
				"tunnel access on %s was not installed within %s; the server may be unreachable",
				access.Server, peerInstallTimeout)
		}
	}
}

func serve(
	ctx context.Context,
	out io.Writer,
	opts *options,
	connectOpts *connectOptions,
	deviceKey wgkey.Key,
	access *api.ConnectResponse,
	target ports.Port,
	serviceName string,
) error {
	clientAddress, err := netip.ParseAddr(access.ClientAddress)
	if err != nil {
		return fmt.Errorf("the controller gave an unusable tunnel address %q: %w", access.ClientAddress, err)
	}
	peerAddress, err := netip.ParseAddr(access.PeerAddress)
	if err != nil {
		return fmt.Errorf("the controller gave an unusable peer address %q: %w", access.PeerAddress, err)
	}
	serverKey, err := wgkey.Parse(access.ServerPublicKey)
	if err != nil {
		return fmt.Errorf("the controller gave an unusable server key: %w", err)
	}

	endpoint := fmt.Sprintf("%s:%d", access.Endpoint.Host, access.Endpoint.Port)

	wireguardTunnel, err := tunnel.Open(tunnel.Config{
		PrivateKey:    deviceKey,
		Address:       clientAddress,
		PeerPublicKey: serverKey,
		PeerAddress:   peerAddress,
		Endpoint:      endpoint,
		Verbose:       opts.verbose,
	})
	if err != nil {
		return err
	}
	defer wireguardTunnel.Close()

	remote := netip.AddrPortFrom(peerAddress, uint16(target.Port)).String()

	forwarder, err := listenLocally(connectOpts, target, wireguardTunnel.DialContext, remote)
	if err != nil {
		return err
	}
	defer forwarder.Close()

	diagnose(ctx, out, wireguardTunnel, remote, endpoint)

	fmt.Fprintf(out, "%s %s -> %s:%d on %s\n",
		serviceName, target.Name, access.Server, target.Port, forwarder.Addr())
	fmt.Fprintln(out, "press ctrl-c to stop")

	return forwarder.Serve(ctx)
}

// listenLocally prefers the service's own port number, so a client configured for the
// real thing needs no change, and falls back to a free one when it is taken.
func listenLocally(
	connectOpts *connectOptions,
	target ports.Port,
	dial forward.DialFunc,
	remote string,
) (*forward.Forwarder, error) {
	if connectOpts.localPort != 0 {
		return forward.Listen(fmt.Sprintf("%s:%d", connectOpts.localHost, connectOpts.localPort), dial, remote)
	}

	forwarder, err := forward.Listen(fmt.Sprintf("%s:%d", connectOpts.localHost, target.Port), dial, remote)
	if err == nil {
		return forwarder, nil
	}
	return forward.Listen(connectOpts.localHost+":0", dial, remote)
}

// diagnose says something useful before the first real connection arrives.
//
// A dial is what makes wireguard handshake in the first place, so the probe both tests
// the far port and starts the tunnel. Whether a handshake happened is what separates
// "the tunnel is not up" from "the tunnel is fine and nothing is listening" - two
// failures that otherwise look the same to whoever is holding the psql prompt.
func diagnose(ctx context.Context, out io.Writer, wireguardTunnel *tunnel.Tunnel, remote string, endpoint string) {
	probeCtx, cancelProbe := context.WithTimeout(ctx, probeTimeout)
	defer cancelProbe()

	connection, dialErr := wireguardTunnel.DialContext(probeCtx, "tcp", remote)
	if dialErr == nil {
		connection.Close()
		return
	}

	handshakeCtx, cancelHandshake := context.WithTimeout(ctx, handshakeTimeout)
	defer cancelHandshake()

	if err := wireguardTunnel.AwaitHandshake(handshakeCtx); err != nil {
		fmt.Fprintf(out, "warning: no wireguard handshake with %s yet.\n", endpoint)
		fmt.Fprintln(out, "         the endpoint may be unreachable, or this device may not be installed on the server.")
		return
	}

	fmt.Fprintf(out, "warning: the tunnel is up but nothing answers on %s.\n", remote)
	fmt.Fprintln(out, "         the service may still be starting; the forward stays open.")
}
