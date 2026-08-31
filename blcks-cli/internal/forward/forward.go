// Package forward proxies a local tcp listener to an address reached through some
// other dialer - in practice the wireguard tunnel's own network stack.
package forward

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"sync"
)

// DialFunc opens the far side of a forwarded connection. It has the shape of
// net.Dialer.DialContext so a plain dialer can stand in for the tunnel in tests.
type DialFunc func(ctx context.Context, network, address string) (net.Conn, error)

type Forwarder struct {
	listener net.Listener
	dial     DialFunc
	remote   string

	connections sync.WaitGroup

	mutex    sync.Mutex
	active   map[net.Conn]struct{}
	stopping bool
}

// Listen binds local without accepting yet, so a caller can report the address it got
// before anything connects. Pass port 0 in local to be given a free one.
func Listen(local string, dial DialFunc, remote string) (*Forwarder, error) {
	listener, err := net.Listen("tcp", local)
	if err != nil {
		return nil, fmt.Errorf("listening on %s: %w", local, err)
	}

	return &Forwarder{
		listener: listener,
		dial:     dial,
		remote:   remote,
		active:   map[net.Conn]struct{}{},
	}, nil
}

// Addr is what was actually bound, which is the only way to learn the port when
// an ephemeral one was asked for.
func (f *Forwarder) Addr() net.Addr { return f.listener.Addr() }

// Serve accepts until ctx is cancelled or Close is called, and returns once every
// connection it started has finished.
func (f *Forwarder) Serve(ctx context.Context) error {
	stopped := make(chan struct{})
	defer close(stopped)

	go func() {
		select {
		case <-ctx.Done():
			f.Close()
		case <-stopped:
		}
	}()

	defer f.connections.Wait()

	for {
		connection, err := f.listener.Accept()
		if err != nil {
			if f.isStopping() {
				// Close was called, so a failed accept is how the loop is meant to end.
				return nil
			}
			return fmt.Errorf("accepting on %s: %w", f.Addr(), err)
		}

		if !f.track(connection) {
			connection.Close()
			return nil
		}

		f.connections.Add(1)
		go func() {
			defer f.connections.Done()
			defer f.forget(connection)
			defer connection.Close()
			f.handle(ctx, connection)
		}()
	}
}

func (f *Forwarder) handle(ctx context.Context, local net.Conn) {
	remote, err := f.dial(ctx, "tcp", f.remote)
	if err != nil {
		// One refused connection is not the forwarder failing - the far side may be
		// starting up, or refusing this client - so the listener stays up.
		return
	}
	defer remote.Close()

	if !f.track(remote) {
		return
	}
	defer f.forget(remote)

	splice(local, remote)
}

// splice copies in both directions and returns when both are done. A direction that
// ends half-closes the far side rather than tearing the whole connection down, so a
// protocol that shuts down one way and keeps reading - which postgres and plain http
// both do - is not cut short.
func splice(a, b net.Conn) {
	var done sync.WaitGroup
	done.Add(2)

	copyOneWay := func(destination, source net.Conn) {
		defer done.Done()
		_, _ = io.Copy(destination, source)
		if closer, ok := destination.(interface{ CloseWrite() error }); ok {
			_ = closer.CloseWrite()
			return
		}
		_ = destination.Close()
	}

	go copyOneWay(a, b)
	go copyOneWay(b, a)

	done.Wait()
}

// track registers a connection so Close can tear it down, and reports whether the
// forwarder is still open. A connection accepted while Close is running is refused
// rather than left behind for nobody to close.
func (f *Forwarder) track(connection net.Conn) bool {
	f.mutex.Lock()
	defer f.mutex.Unlock()

	if f.stopping {
		return false
	}
	f.active[connection] = struct{}{}
	return true
}

func (f *Forwarder) forget(connection net.Conn) {
	f.mutex.Lock()
	defer f.mutex.Unlock()
	delete(f.active, connection)
}

func (f *Forwarder) isStopping() bool {
	f.mutex.Lock()
	defer f.mutex.Unlock()
	return f.stopping
}

// Close stops accepting and tears down whatever is still connected.
//
// Waiting for a live connection to end on its own would mean ctrl-c does nothing while
// a client is still attached - a psql session left open would hold the CLI hostage - so
// closing is what unblocks the copies rather than politeness. It is safe to call more
// than once, and from any goroutine.
func (f *Forwarder) Close() error {
	f.mutex.Lock()
	if f.stopping {
		f.mutex.Unlock()
		return nil
	}
	f.stopping = true

	connections := make([]net.Conn, 0, len(f.active))
	for connection := range f.active {
		connections = append(connections, connection)
	}
	f.active = map[net.Conn]struct{}{}
	f.mutex.Unlock()

	err := f.listener.Close()
	for _, connection := range connections {
		_ = connection.Close()
	}

	if err != nil && !errors.Is(err, net.ErrClosed) {
		return err
	}
	return nil
}
