// Package tunnel runs a wireguard peer entirely in this process.
//
// There is no network interface, no route and no root: the device is wired to a
// userspace network stack, and connections through it are made by dialing that stack
// rather than the operating system's. Two consequences matter. Every server can use the
// same tunnel subnet without colliding, because each tunnel is its own isolated stack.
// And nothing on the machine outside this process can reach the far side, so a forgotten
// tunnel leaks no access.
package tunnel

import (
	"context"
	"fmt"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"

	"github.com/pellepelster/blcks/blcks-cli/internal/wgkey"
)

const (
	// Small enough to survive any path without fragmenting, which matters more here
	// than the throughput a larger one would buy.
	DefaultMTU = 1280

	DefaultKeepalive = 25 * time.Second

	handshakePollInterval = 100 * time.Millisecond
)

type Config struct {
	// PrivateKey is this device's own half. It never leaves the machine.
	PrivateKey wgkey.Key
	// Address is this device's address inside the tunnel, as the controller allocated it.
	Address netip.Addr

	PeerPublicKey wgkey.Key
	// PeerAddress is the server's address inside the tunnel; everything is dialed there.
	PeerAddress netip.Addr
	// Endpoint is where the server's wireguard listens, as host:port over udp.
	Endpoint string

	Keepalive time.Duration
	MTU       int
	Verbose   bool
}

type Tunnel struct {
	device *device.Device
	stack  *netstack.Net
	peer   netip.Addr
}

// Open brings the device up. It returns as soon as the device is configured - wireguard
// says nothing about whether the far side is there, so use AwaitHandshake for that.
func Open(cfg Config) (*Tunnel, error) {
	if cfg.PrivateKey.IsZero() {
		return nil, fmt.Errorf("no private key")
	}
	if !cfg.Address.IsValid() || !cfg.PeerAddress.IsValid() {
		return nil, fmt.Errorf("tunnel needs both a local and a peer address")
	}

	mtu := cfg.MTU
	if mtu == 0 {
		mtu = DefaultMTU
	}
	keepalive := cfg.Keepalive
	if keepalive == 0 {
		keepalive = DefaultKeepalive
	}

	// wireguard-go's bind parses the endpoint as a literal address, so a hostname has
	// to be resolved here rather than handed over as it came from the controller.
	endpoint, err := resolveEndpoint(cfg.Endpoint)
	if err != nil {
		return nil, err
	}

	tunDevice, stack, err := netstack.CreateNetTUN([]netip.Addr{cfg.Address}, []netip.Addr{}, mtu)
	if err != nil {
		return nil, fmt.Errorf("creating the userspace network stack: %w", err)
	}

	level := device.LogLevelSilent
	if cfg.Verbose {
		level = device.LogLevelVerbose
	}

	wireguardDevice := device.NewDevice(tunDevice, conn.NewDefaultBind(), device.NewLogger(level, "wireguard: "))

	if err := wireguardDevice.IpcSet(uapiConfig(cfg, endpoint, keepalive)); err != nil {
		wireguardDevice.Close()
		return nil, fmt.Errorf("configuring the wireguard device: %w", err)
	}

	if err := wireguardDevice.Up(); err != nil {
		wireguardDevice.Close()
		return nil, fmt.Errorf("bringing the wireguard device up: %w", err)
	}

	return &Tunnel{device: wireguardDevice, stack: stack, peer: cfg.PeerAddress}, nil
}

// uapiConfig renders what wireguard-go's ipc takes: hex keys, one setting per line.
func uapiConfig(cfg Config, endpoint netip.AddrPort, keepalive time.Duration) string {
	return strings.Join([]string{
		"private_key=" + cfg.PrivateKey.Hex(),
		"public_key=" + cfg.PeerPublicKey.Hex(),
		"endpoint=" + endpoint.String(),
		// Only the server itself: this device has no business routing anything else.
		"allowed_ip=" + cfg.PeerAddress.String() + "/32",
		"persistent_keepalive_interval=" + strconv.Itoa(int(keepalive.Seconds())),
		"",
	}, "\n")
}

func resolveEndpoint(endpoint string) (netip.AddrPort, error) {
	if parsed, err := netip.ParseAddrPort(endpoint); err == nil {
		return parsed, nil
	}

	host, port, err := net.SplitHostPort(endpoint)
	if err != nil {
		return netip.AddrPort{}, fmt.Errorf("endpoint %q is not host:port: %w", endpoint, err)
	}

	number, err := strconv.ParseUint(port, 10, 16)
	if err != nil {
		return netip.AddrPort{}, fmt.Errorf("endpoint %q has no numeric port: %w", endpoint, err)
	}

	addresses, err := net.DefaultResolver.LookupNetIP(context.Background(), "ip", host)
	if err != nil || len(addresses) == 0 {
		return netip.AddrPort{}, fmt.Errorf("cannot resolve endpoint host %q: %w", host, err)
	}

	return netip.AddrPortFrom(addresses[0].Unmap(), uint16(number)), nil
}

// PeerAddr is the server's address inside the tunnel, which is what everything dials.
func (t *Tunnel) PeerAddr() netip.Addr { return t.peer }

// DialContext opens a tcp connection through the tunnel. Its shape is forward.DialFunc.
func (t *Tunnel) DialContext(ctx context.Context, network, address string) (net.Conn, error) {
	switch network {
	case "tcp", "tcp4", "tcp6":
	default:
		return nil, fmt.Errorf("the tunnel carries tcp, not %q", network)
	}

	target, err := netip.ParseAddrPort(address)
	if err != nil {
		return nil, fmt.Errorf("tunnel target %q is not addr:port: %w", address, err)
	}

	connection, err := t.stack.DialContextTCPAddrPort(ctx, target)
	if err != nil {
		return nil, err
	}
	return connection, nil
}

// AwaitHandshake waits until the peer has completed a handshake.
//
// Wireguard only handshakes when there is something to send, so this has to be raced
// against traffic - the first forwarded connection, or a probe - rather than awaited on
// its own. It exists to tell two failures apart that otherwise look identical: a tunnel
// that never came up (unreachable endpoint, wrong key, peer not installed on the server)
// and a tunnel that is fine with nothing listening on the far port.
func (t *Tunnel) AwaitHandshake(ctx context.Context) error {
	ticker := time.NewTicker(handshakePollInterval)
	defer ticker.Stop()

	for {
		done, err := t.handshaken()
		if err != nil {
			return err
		}
		if done {
			return nil
		}

		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-ticker.C:
		}
	}
}

func (t *Tunnel) handshaken() (bool, error) {
	state, err := t.device.IpcGet()
	if err != nil {
		return false, fmt.Errorf("reading the wireguard device state: %w", err)
	}

	for _, line := range strings.Split(state, "\n") {
		value, found := strings.CutPrefix(line, "last_handshake_time_sec=")
		if !found {
			continue
		}
		if seconds, err := strconv.ParseInt(strings.TrimSpace(value), 10, 64); err == nil && seconds > 0 {
			return true, nil
		}
	}
	return false, nil
}

func (t *Tunnel) Close() error {
	t.device.Close()
	return nil
}
