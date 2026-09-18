package cli

import (
	"context"
	"fmt"
	"io"
	"net/netip"
	"sync"
	"time"

	"github.com/spf13/cobra"

	"github.com/pellepelster/blcks/blcks-cli/internal/api"
	"github.com/pellepelster/blcks/blcks-cli/internal/client"
	"github.com/pellepelster/blcks/blcks-cli/internal/config"
	"github.com/pellepelster/blcks/blcks-cli/internal/forward"
	"github.com/pellepelster/blcks/blcks-cli/internal/ports"
	"github.com/pellepelster/blcks/blcks-cli/internal/progress"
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
			"wireguard tunnel this process runs. <service> is the name of the service, as\n" +
			"`services list` prints it. The command keeps running with the port open until\n" +
			"it is ended with ctrl-c, and then exits 0; run it in the background to use the\n" +
			"port from the same script.\n\n" +
			"Side effects, on the first run only: a device key is made in the configuration\n" +
			"directory, and this device is installed as a peer on the service's machine,\n" +
			"which is an ansible run and takes a minute or so. Later runs open the tunnel\n" +
			"at once.\n\n" +
			"Nothing goes to stdout. What it is waiting for, the local address once the\n" +
			"port is open, and any warning go to stderr. The local port is the service's\n" +
			"own port number when it is free, else a free one; --local-port pins it.\n" +
			"--environment is needed only when the service runs in more than one, and\n" +
			"--port only when the service exports more than one.",
		Example: "  blcks-cli connect postgres-1\n" +
			"  blcks-cli connect postgres-1 --local-port 15432\n" +
			"  blcks-cli connect app --environment staging --port metrics\n" +
			"  blcks-cli connect postgres-1 &  # then psql -h 127.0.0.1 -p 5432",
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

	// Everything connect prints is a message rather than an answer: what it produces is the open
	// port, not text. So all of it goes to stderr, and a shell that redirects stdout gets nothing.
	messages := cmd.ErrOrStderr()

	session, err := newSession(opts)
	if err != nil {
		return err
	}

	deviceKey, created, err := session.dir.DeviceKey()
	if err != nil {
		return err
	}
	if created {
		fmt.Fprintf(messages, "generated a device key in %s\n", session.dir.Path())
	}

	service, err := resolveService(ctx, session, selector{name: serviceName})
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

	access, err := awaitAccess(ctx, messages, session, service.Id, request)
	if err != nil {
		return err
	}

	target, err := ports.Resolve(exportedPorts(access), connectOpts.port, access.ServiceType)
	if err != nil {
		return err
	}

	return serve(ctx, messages, opts, connectOpts, deviceKey, access, target, service.Name)
}

// spinnerInterval is how often the waiting line is redrawn. Faster than a poll of the far
// side, because what it says is that this process is alive, not what the far side answered.
const spinnerInterval = 100 * time.Millisecond

// waitFor says that something on the far side is being waited for, and answers the function
// that ends it. Every caller defers that function, so the line is closed whether the wait
// ended in an answer or in an error.
//
// On a terminal the line is rewritten with how long the wait has been going, which is what
// says that a minute of silence is an ansible run rather than a hang. Without one it is said
// once, exactly as it was said before there was a spinner, so a build log gets one line.
func waitFor(messages io.Writer, label string) func() {
	if !progress.IsTerminal(messages) {
		fmt.Fprintf(messages, "%s...\n", label)
		return func() {}
	}

	waiter := progress.NewWaiter(messages, label)
	waiter.Tick()

	stop, stopped := make(chan struct{}), make(chan struct{})
	go func() {
		defer close(stopped)

		ticker := time.NewTicker(spinnerInterval)
		defer ticker.Stop()

		for {
			select {
			case <-stop:
				return
			case <-ticker.C:
				waiter.Tick()
			}
		}
	}()

	// The goroutine is waited for before the line is closed, so nothing printed after this
	// returns can land on top of a frame drawn half a moment ago.
	//
	// Idempotent, because a caller that has something to print ends the line where it prints
	// and still defers this against the paths that do not.
	var once sync.Once
	return func() {
		once.Do(func() {
			close(stop)
			<-stopped
			waiter.Done()
		})
	}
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
	messages io.Writer,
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

	// Installing the peer is an ansible run on the server, so this is the wait that is
	// measured in minutes rather than the one measured in seconds.
	defer waitFor(messages, fmt.Sprintf("installing tunnel access on %s", access.Server))()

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
				"tunnel access on %s was not installed within %s; the server may be unreachable. "+
					"Try again in a few minutes, or look at the status of the deployment in the console",
				access.Server, peerInstallTimeout)
		}
	}
}

func serve(
	ctx context.Context,
	messages io.Writer,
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

	diagnose(ctx, messages, wireguardTunnel, remote, endpoint)

	fmt.Fprintf(messages, "%s %s -> %s:%d on %s\n",
		serviceName, target.Name, access.Server, target.Port, forwarder.Addr())
	fmt.Fprintln(messages, "press ctrl-c to stop")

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
func diagnose(ctx context.Context, messages io.Writer, wireguardTunnel *tunnel.Tunnel, remote string, endpoint string) {
	probeCtx, cancelProbe := context.WithTimeout(ctx, probeTimeout)
	defer cancelProbe()

	// The dial is what makes the tunnel handshake, so this is the pause before anything is
	// forwarded: quiet when the far side answers, and the whole of probeTimeout when it does
	// not.
	stopWaiting := waitFor(messages, fmt.Sprintf("opening the tunnel to %s", remote))
	defer stopWaiting()

	connection, dialErr := wireguardTunnel.DialContext(probeCtx, "tcp", remote)
	if dialErr == nil {
		connection.Close()
		return
	}

	handshakeCtx, cancelHandshake := context.WithTimeout(ctx, handshakeTimeout)
	defer cancelHandshake()

	handshakeErr := wireguardTunnel.AwaitHandshake(handshakeCtx)

	// Every path below prints, so the waiting line is closed first: a warning appended to a
	// half-drawn frame is how a reader ends up with one unreadable line at the worst moment.
	stopWaiting()

	if handshakeErr != nil {
		fmt.Fprintf(messages, "warning: no wireguard handshake with %s yet.\n", endpoint)
		fmt.Fprintln(messages, "         the endpoint may be unreachable, or this device may not be installed on the server.")
		return
	}

	fmt.Fprintf(messages, "warning: the tunnel is up but nothing answers on %s.\n", remote)
	fmt.Fprintln(messages, "         the service may still be starting; the forward stays open.")
}
