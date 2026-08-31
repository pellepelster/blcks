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
	// How long to wait for the peer to be installed on the server. Installing it is an
	// ansible run, which is why this is minutes rather than seconds.
	peerInstallTimeout  = 5 * time.Minute
	peerInstallInterval = 3 * time.Second

	// Long enough for a handshake across a slow path, short enough to report a tunnel
	// that is never coming up rather than hanging.
	probeTimeout     = 15 * time.Second
	handshakeTimeout = 2 * time.Second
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
	flags.StringVar(&connectOpts.deviceName, "device-name", "", "How this machine is named in the device list (default user@hostname)")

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

	access, err := awaitAccess(ctx, out, session, service.Id, client.ConnectRequest{
		Environment: connectOpts.environment,
		PublicKey:   deviceKey.Public().String(),
		DeviceName:  deviceName,
	})
	if err != nil {
		return err
	}

	target, err := ports.Resolve(access.Ports, connectOpts.port, access.ServiceType)
	if err != nil {
		return err
	}

	return serve(ctx, out, opts, connectOpts, deviceKey, access, target, service.Name)
}

// resolveService turns the name a person typed into the id the API is keyed by. The
// lookup belongs here rather than in the backend: the API addresses an entity by id,
// and a CLI is one of the few places a human types a name.
func resolveService(ctx context.Context, session *session, name string) (api.ServiceResponse, error) {
	services, httpResponse, err := session.api(ctx).ServicesControllerAPI.List(ctx).Execute()
	if err != nil {
		return api.ServiceResponse{}, client.Error(err, httpResponse)
	}

	var known []string
	for _, service := range services {
		if service.Name == name {
			return service, nil
		}
		known = append(known, service.Name)
	}

	if len(known) == 0 {
		return api.ServiceResponse{}, fmt.Errorf("no service %q, and this tenant has none", name)
	}
	return api.ServiceResponse{}, fmt.Errorf("no service %q, available: %s", name, strings.Join(known, ", "))
}

// awaitAccess asks for access and waits while the peer is installed on the server.
func awaitAccess(
	ctx context.Context,
	out io.Writer,
	session *session,
	serviceID string,
	request client.ConnectRequest,
) (client.ConnectResponse, error) {
	connectClient := session.connectClient(ctx)

	access, err := connectClient.Request(ctx, serviceID, request)
	if err != nil {
		return client.ConnectResponse{}, err
	}
	if access.Ready() {
		return access, nil
	}

	fmt.Fprintf(out, "installing tunnel access on %s, this takes a moment...\n", access.Server)

	deadline := time.Now().Add(peerInstallTimeout)
	for {
		select {
		case <-ctx.Done():
			return client.ConnectResponse{}, ctx.Err()
		case <-time.After(peerInstallInterval):
		}

		access, err = connectClient.Request(ctx, serviceID, request)
		if err != nil {
			return client.ConnectResponse{}, err
		}
		if access.Ready() {
			return access, nil
		}
		if time.Now().After(deadline) {
			return client.ConnectResponse{}, fmt.Errorf(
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
	access client.ConnectResponse,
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

	wireguardTunnel, err := tunnel.Open(tunnel.Config{
		PrivateKey:    deviceKey,
		Address:       clientAddress,
		PeerPublicKey: serverKey,
		PeerAddress:   peerAddress,
		Endpoint:      access.Endpoint.Address(),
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

	diagnose(ctx, out, wireguardTunnel, remote, access)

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
func diagnose(ctx context.Context, out io.Writer, wireguardTunnel *tunnel.Tunnel, remote string, access client.ConnectResponse) {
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
		fmt.Fprintf(out, "warning: no wireguard handshake with %s yet.\n", access.Endpoint.Address())
		fmt.Fprintln(out, "         the endpoint may be unreachable, or this device may not be installed on the server.")
		return
	}

	fmt.Fprintf(out, "warning: the tunnel is up but nothing answers on %s.\n", remote)
	fmt.Fprintln(out, "         the service may still be starting; the forward stays open.")
}
