package forward_test

import (
	"bufio"
	"context"
	"fmt"
	"io"
	"net"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/pellepelster/blcks/blcks-cli/internal/forward"
)

// The forwarder does not know a tunnel from an ordinary dialer, so these use a plain one:
// what is under test is the accept loop, the copying and the shutdown, not wireguard.

func TestForwardsToTheRemote(t *testing.T) {
	remote := startEcho(t)

	forwarder, err := forward.Listen("127.0.0.1:0", (&net.Dialer{}).DialContext, remote)
	if err != nil {
		t.Fatalf("listening: %v", err)
	}

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()

	served := make(chan error, 1)
	go func() { served <- forwarder.Serve(ctx) }()

	for _, message := range []string{"first", "second"} {
		if got := roundTrip(t, forwarder.Addr().String(), message); got != "pong: "+message {
			t.Fatalf("got %q, want %q", got, "pong: "+message)
		}
	}

	forwarder.Close()
	if err := <-served; err != nil {
		t.Fatalf("serve ended with %v", err)
	}
}

func TestCarriesSeveralConnectionsAtOnce(t *testing.T) {
	remote := startEcho(t)

	forwarder, err := forward.Listen("127.0.0.1:0", (&net.Dialer{}).DialContext, remote)
	if err != nil {
		t.Fatalf("listening: %v", err)
	}
	defer forwarder.Close()

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	go forwarder.Serve(ctx)

	var waiting sync.WaitGroup
	for i := 0; i < 8; i++ {
		waiting.Add(1)
		go func(n int) {
			defer waiting.Done()
			message := fmt.Sprintf("message-%d", n)
			if got := roundTrip(t, forwarder.Addr().String(), message); got != "pong: "+message {
				t.Errorf("got %q, want %q", got, "pong: "+message)
			}
		}(i)
	}
	waiting.Wait()
}

func TestServeStopsWhenTheContextIsCancelled(t *testing.T) {
	remote := startEcho(t)

	forwarder, err := forward.Listen("127.0.0.1:0", (&net.Dialer{}).DialContext, remote)
	if err != nil {
		t.Fatalf("listening: %v", err)
	}
	defer forwarder.Close()

	ctx, cancel := context.WithCancel(context.Background())
	served := make(chan error, 1)
	go func() { served <- forwarder.Serve(ctx) }()

	cancel()

	select {
	case err := <-served:
		if err != nil {
			t.Fatalf("serve ended with %v", err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("serve did not return after the context was cancelled")
	}
}

func TestAStillbornRemoteDoesNotStopTheListener(t *testing.T) {
	// Nothing is listening at this address, so the first forwarded connection fails.
	// The listener has to survive that: a service that is starting up should not take
	// the forward down with it.
	dead := deadAddress(t)
	remote := startEcho(t)

	dialAttempts := 0
	dial := func(ctx context.Context, network, address string) (net.Conn, error) {
		dialAttempts++
		if dialAttempts == 1 {
			return (&net.Dialer{}).DialContext(ctx, network, dead)
		}
		return (&net.Dialer{}).DialContext(ctx, network, remote)
	}

	forwarder, err := forward.Listen("127.0.0.1:0", dial, remote)
	if err != nil {
		t.Fatalf("listening: %v", err)
	}
	defer forwarder.Close()

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	go forwarder.Serve(ctx)

	// The first connection is closed without an answer.
	first, err := net.Dial("tcp", forwarder.Addr().String())
	if err != nil {
		t.Fatalf("dialing: %v", err)
	}
	fmt.Fprintln(first, "dropped")
	io.ReadAll(first)
	first.Close()

	if got := roundTrip(t, forwarder.Addr().String(), "after"); got != "pong: after" {
		t.Fatalf("got %q after a failed dial, want %q", got, "pong: after")
	}
}

func TestCloseTearsDownALiveConnection(t *testing.T) {
	// What ctrl-c has to do: a client that is still attached must not hold the forward
	// open, or the CLI would sit there until whoever ran psql decides to quit.
	remote := startEcho(t)

	forwarder, err := forward.Listen("127.0.0.1:0", (&net.Dialer{}).DialContext, remote)
	if err != nil {
		t.Fatalf("listening: %v", err)
	}

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()

	served := make(chan error, 1)
	go func() { served <- forwarder.Serve(ctx) }()

	// Connected and idle: the echo server answers only after a newline, so neither side
	// closes on its own and the copies stay blocked.
	connection, err := net.DialTimeout("tcp", forwarder.Addr().String(), 5*time.Second)
	if err != nil {
		t.Fatalf("dialing: %v", err)
	}
	defer connection.Close()

	forwarder.Close()

	select {
	case err := <-served:
		if err != nil {
			t.Fatalf("serve ended with %v", err)
		}
	case <-time.After(10 * time.Second):
		t.Fatal("serve did not return while a connection was still open")
	}
}

func TestCloseIsIdempotent(t *testing.T) {
	forwarder, err := forward.Listen("127.0.0.1:0", (&net.Dialer{}).DialContext, "127.0.0.1:1")
	if err != nil {
		t.Fatalf("listening: %v", err)
	}

	if err := forwarder.Close(); err != nil {
		t.Fatalf("first close: %v", err)
	}
	if err := forwarder.Close(); err != nil {
		t.Fatalf("second close: %v", err)
	}
}

func roundTrip(t *testing.T, address, message string) string {
	t.Helper()

	connection, err := net.DialTimeout("tcp", address, 5*time.Second)
	if err != nil {
		t.Fatalf("dialing %s: %v", address, err)
	}
	defer connection.Close()

	if _, err := fmt.Fprintln(connection, message); err != nil {
		t.Fatalf("writing: %v", err)
	}

	connection.SetReadDeadline(time.Now().Add(5 * time.Second))
	answer, err := bufio.NewReader(connection).ReadString('\n')
	if err != nil {
		t.Fatalf("reading: %v", err)
	}
	return strings.TrimSpace(answer)
}

func startEcho(t *testing.T) string {
	t.Helper()

	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("starting the echo server: %v", err)
	}
	t.Cleanup(func() { listener.Close() })

	go func() {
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
	}()

	return listener.Addr().String()
}

// deadAddress is an address nothing listens on: bound to learn a free port, then released.
func deadAddress(t *testing.T) string {
	t.Helper()

	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("finding a free port: %v", err)
	}
	address := listener.Addr().String()
	listener.Close()
	return address
}
