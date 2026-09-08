package tunnel_test

import (
	"bufio"
	"context"
	"fmt"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"testing"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"

	"github.com/pellepelster/blcks/blcks-cli/internal/forward"
	"github.com/pellepelster/blcks/blcks-cli/internal/tunnel"
	"github.com/pellepelster/blcks/blcks-cli/internal/wgkey"
)

// Both sides of a real tunnel, in one process: a server device standing in for the one a
// blcks machine runs, and the client device the CLI opens. Nothing is mocked - these are
// wireguard's own handshake and transport over loopback udp - so this covers the whole
// path a forwarded connection takes.

const (
	serverTunnelAddress = "10.190.0.1"
	clientTunnelAddress = "10.190.0.2"
	servicePort         = 5432
	testMTU             = 1280
)

func TestForwardsThroughTheTunnel(t *testing.T) {
	server := startServer(t)

	clientTunnel, err := tunnel.Open(tunnel.Config{
		PrivateKey:    server.clientKey,
		Address:       netip.MustParseAddr(clientTunnelAddress),
		PeerPublicKey: server.publicKey,
		PeerAddress:   netip.MustParseAddr(serverTunnelAddress),
		Endpoint:      net.JoinHostPort("127.0.0.1", strconv.Itoa(server.listenPort)),
		MTU:           testMTU,
	})
	if err != nil {
		t.Fatalf("opening the tunnel: %v", err)
	}
	t.Cleanup(func() { clientTunnel.Close() })

	remote := netip.AddrPortFrom(netip.MustParseAddr(serverTunnelAddress), servicePort).String()

	forwarder, err := forward.Listen("127.0.0.1:0", clientTunnel.DialContext, remote)
	if err != nil {
		t.Fatalf("listening locally: %v", err)
	}
	t.Cleanup(func() { forwarder.Close() })

	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()

	served := make(chan error, 1)
	go func() { served <- forwarder.Serve(ctx) }()

	// The local socket is an ordinary tcp address; nothing about the caller knows a
	// tunnel is involved, which is the whole point of the forward.
	connection, err := net.DialTimeout("tcp", forwarder.Addr().String(), 15*time.Second)
	if err != nil {
		t.Fatalf("dialing the forwarded port: %v", err)
	}
	defer connection.Close()

	if _, err := fmt.Fprintln(connection, "ping"); err != nil {
		t.Fatalf("writing through the forward: %v", err)
	}

	connection.SetReadDeadline(time.Now().Add(15 * time.Second))
	answer, err := bufio.NewReader(connection).ReadString('\n')
	if err != nil {
		t.Fatalf("reading through the forward: %v", err)
	}

	if strings.TrimSpace(answer) != "pong: ping" {
		t.Fatalf("got %q through the tunnel, want %q", strings.TrimSpace(answer), "pong: ping")
	}

	// Traffic flowed, so the handshake must already have happened.
	handshakeCtx, cancelHandshake := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancelHandshake()
	if err := clientTunnel.AwaitHandshake(handshakeCtx); err != nil {
		t.Fatalf("no handshake recorded after traffic passed: %v", err)
	}

	connection.Close()
	forwarder.Close()
	if err := <-served; err != nil {
		t.Fatalf("serving ended with %v", err)
	}
}

func TestOpenRejectsAnIncompleteConfig(t *testing.T) {
	t.Run("without a private key", func(t *testing.T) {
		_, err := tunnel.Open(tunnel.Config{
			Address:     netip.MustParseAddr(clientTunnelAddress),
			PeerAddress: netip.MustParseAddr(serverTunnelAddress),
			Endpoint:    "127.0.0.1:51820",
		})
		if err == nil {
			t.Fatal("expected an error")
		}
	})

	t.Run("without addresses", func(t *testing.T) {
		key, _ := wgkey.GeneratePrivate()
		_, err := tunnel.Open(tunnel.Config{PrivateKey: key, Endpoint: "127.0.0.1:51820"})
		if err == nil {
			t.Fatal("expected an error")
		}
	})

	t.Run("with an endpoint that names no port", func(t *testing.T) {
		key, _ := wgkey.GeneratePrivate()
		_, err := tunnel.Open(tunnel.Config{
			PrivateKey:  key,
			Address:     netip.MustParseAddr(clientTunnelAddress),
			PeerAddress: netip.MustParseAddr(serverTunnelAddress),
			Endpoint:    "127.0.0.1",
		})
		if err == nil {
			t.Fatal("expected an error")
		}
	})
}

type testServer struct {
	publicKey  wgkey.Key
	clientKey  wgkey.Key
	listenPort int
}

// startServer stands up the wireguard peer a blcks machine would run, with an echo
// service listening inside the tunnel where the real one listens on the machine.
func startServer(t *testing.T) testServer {
	t.Helper()

	serverKey, err := wgkey.GeneratePrivate()
	if err != nil {
		t.Fatalf("generating the server key: %v", err)
	}
	clientKey, err := wgkey.GeneratePrivate()
	if err != nil {
		t.Fatalf("generating the client key: %v", err)
	}

	tunDevice, stack, err := netstack.CreateNetTUN(
		[]netip.Addr{netip.MustParseAddr(serverTunnelAddress)}, []netip.Addr{}, testMTU)
	if err != nil {
		t.Fatalf("creating the server stack: %v", err)
	}

	serverDevice := device.NewDevice(tunDevice, conn.NewDefaultBind(), device.NewLogger(device.LogLevelSilent, "server: "))
	t.Cleanup(serverDevice.Close)

	// listen_port=0 takes whatever udp port is free; which one that was is read back
	// below, so nothing here has to guess at a port and race another test for it.
	configuration := strings.Join([]string{
		"private_key=" + serverKey.Hex(),
		"listen_port=0",
		"public_key=" + clientKey.Public().Hex(),
		"allowed_ip=" + clientTunnelAddress + "/32",
		"",
	}, "\n")

	if err := serverDevice.IpcSet(configuration); err != nil {
		t.Fatalf("configuring the server device: %v", err)
	}
	if err := serverDevice.Up(); err != nil {
		t.Fatalf("bringing the server device up: %v", err)
	}

	listener, err := stack.ListenTCPAddrPort(netip.AddrPortFrom(netip.MustParseAddr(serverTunnelAddress), servicePort))
	if err != nil {
		t.Fatalf("listening inside the server tunnel: %v", err)
	}
	t.Cleanup(func() { listener.Close() })

	go echo(listener)

	return testServer{publicKey: serverKey.Public(), clientKey: clientKey, listenPort: listenPort(t, serverDevice)}
}

func echo(listener net.Listener) {
	for {
		connection, err := listener.Accept()
		if err != nil {
			return
		}
		go func() {
			defer connection.Close()
			line, err := bufio.NewReader(connection).ReadString('\n')
			if err != nil {
				return
			}
			fmt.Fprintf(connection, "pong: %s\n", strings.TrimSpace(line))
		}()
	}
}

func listenPort(t *testing.T, wireguardDevice *device.Device) int {
	t.Helper()

	state, err := wireguardDevice.IpcGet()
	if err != nil {
		t.Fatalf("reading the server device state: %v", err)
	}

	for _, line := range strings.Split(state, "\n") {
		if value, found := strings.CutPrefix(line, "listen_port="); found {
			port, err := strconv.Atoi(strings.TrimSpace(value))
			if err != nil {
				t.Fatalf("the server device reported an unusable listen port %q", value)
			}
			return port
		}
	}

	t.Fatal("the server device reported no listen port")
	return 0
}
