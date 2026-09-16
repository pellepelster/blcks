package progress

import (
	"bytes"
	"io"
	"os"
	"strings"
	"testing"
	"time"
)

// at returns a clock a test drives itself, so what is drawn does not depend on how fast the
// test ran.
func at(start time.Time, step time.Duration) func() time.Time {
	now := start
	return func() time.Time {
		now = now.Add(step)
		return now
	}
}

func TestBarDrawsTheShareThatIsDone(t *testing.T) {
	var out bytes.Buffer

	bar := New(&out, 100, "app.jar")
	bar.now = at(time.Now(), redrawInterval)

	bar.Add(50)
	drawn := out.String()

	if !strings.Contains(drawn, " 50%") {
		t.Errorf("the share should be drawn, got %q", drawn)
	}
	if !strings.HasPrefix(drawn, "\rapp.jar [") {
		t.Errorf("the line should be rewritten from its start and named, got %q", drawn)
	}
	// half the meter filled, and the rest of it held open so the line does not change width
	if !strings.Contains(drawn, strings.Repeat("=", barWidth/2)+strings.Repeat(" ", barWidth/2)) {
		t.Errorf("half the meter should be filled, got %q", drawn)
	}
}

// The upload is over well before the command is: the server hashes and stores what it was sent
// before it answers. A line left at 100% with a rate on it reads as a hang.
func TestBarSaysItIsWaitingOnTheServerWhenTheBytesAreGone(t *testing.T) {
	var out bytes.Buffer

	bar := New(&out, 100, "app.jar")
	bar.now = at(time.Now(), redrawInterval)

	bar.Add(100)
	drawn := out.String()

	if !strings.Contains(drawn, "100%") || !strings.Contains(drawn, "storing...") {
		t.Errorf("a finished transfer should say it is waiting, got %q", drawn)
	}
}

// Redrawing on every read would spend the transfer drawing it, so a tick that is too soon is
// skipped - unless it is the last one, which is always drawn.
func TestBarDrawsAtMostOncePerInterval(t *testing.T) {
	var out bytes.Buffer

	bar := New(&out, 100, "app.jar")
	bar.now = at(time.Now(), redrawInterval/10)

	for range 9 {
		bar.Add(1)
	}
	if frames := strings.Count(out.String(), "\r"); frames != 1 {
		t.Errorf("want one frame in the first interval, got %d: %q", frames, out.String())
	}

	bar.Add(91)
	if !strings.Contains(out.String(), "100%") {
		t.Errorf("the last byte should always be drawn, got %q", out.String())
	}
}

func TestBarEndsItsLineOnlyWhenItDrewOne(t *testing.T) {
	var drawn, never bytes.Buffer

	bar := New(&drawn, 100, "app.jar")
	bar.now = at(time.Now(), redrawInterval)
	bar.Add(100)
	bar.Done()

	if !strings.HasSuffix(drawn.String(), "\n") {
		t.Errorf("a drawn bar should end its line, got %q", drawn.String())
	}

	// nothing was ever drawn, so there is no line to end and the next message starts the line
	quiet := New(&never, 100, "app.jar")
	quiet.now = at(time.Now(), 0)
	quiet.Done()

	if never.Len() != 0 {
		t.Errorf("a bar that drew nothing should end nothing, got %q", never.String())
	}
}

// A nil bar is what a caller without a terminal holds, so every method has to take one.
func TestNilBarDrawsNothingAndHandsTheReaderBack(t *testing.T) {
	var nothing *Bar

	nothing.Add(10)
	nothing.Done()

	reader := strings.NewReader("the-bytes")
	if wrapped := nothing.Wrap(reader); wrapped != io.Reader(reader) {
		t.Error("a nil bar should hand the reader back as it is")
	}
}

// Nothing to measure is nothing to draw, rather than a division by zero.
func TestNewAnswersNothingForAnEmptyTransfer(t *testing.T) {
	if bar := New(io.Discard, 0, "app.jar"); bar != nil {
		t.Error("a transfer of nothing should get no bar")
	}
}

func TestWrapCountsWhatIsReadThrough(t *testing.T) {
	var out bytes.Buffer

	bar := New(&out, 9, "app.jar")
	bar.now = at(time.Now(), redrawInterval)

	read, err := io.ReadAll(bar.Wrap(strings.NewReader("the-bytes")))
	if err != nil {
		t.Fatal(err)
	}
	if string(read) != "the-bytes" {
		t.Errorf("the reader should hand on what it read, got %q", read)
	}
	if !strings.Contains(out.String(), "100%") {
		t.Errorf("reading through should move the bar, got %q", out.String())
	}
}

// A buffer is not a terminal, and neither is a pipe; only a character device is.
func TestIsTerminalSaysNoForAnythingButOne(t *testing.T) {
	if IsTerminal(&bytes.Buffer{}) {
		t.Error("a buffer is not a terminal")
	}

	reader, writer, err := os.Pipe()
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		reader.Close()
		writer.Close()
	})

	if IsTerminal(writer) {
		t.Error("a pipe is not a terminal")
	}
}

func TestBytesReadsAsAPersonReadsASize(t *testing.T) {
	for _, testCase := range []struct {
		count int64
		want  string
	}{
		{512, "512 B"},
		{1024, "1.0 KiB"},
		{1536, "1.5 KiB"},
		{5 * 1024 * 1024, "5.0 MiB"},
		{2 * 1024 * 1024 * 1024, "2.0 GiB"},
	} {
		if got := Bytes(testCase.count); got != testCase.want {
			t.Errorf("Bytes(%d) = %q, want %q", testCase.count, got, testCase.want)
		}
	}
}

func TestWaiterSaysWhatItWaitsForAndHowLong(t *testing.T) {
	var out bytes.Buffer

	waiter := NewWaiter(&out, "installing tunnel access on server-1")
	// from the waiter's own start, because elapsed truncates the way a stopwatch does
	waiter.now = func() time.Time { return waiter.started.Add(18 * time.Second) }

	waiter.Tick()
	drawn := out.String()

	if !strings.Contains(drawn, "installing tunnel access on server-1") {
		t.Errorf("the line should say what is being waited for, got %q", drawn)
	}
	if !strings.Contains(drawn, "(18s)") {
		t.Errorf("the line should say how long it has been, got %q", drawn)
	}
	if !strings.HasPrefix(drawn, "\r") {
		t.Errorf("the line should be rewritten from its start, got %q", drawn)
	}
}

// A wait of minutes is what the peer install is, and seconds alone stop reading as a duration
// somewhere past a hundred of them.
func TestWaiterCountsPastAMinuteInMinutes(t *testing.T) {
	var out bytes.Buffer

	waiter := NewWaiter(&out, "installing")
	waiter.now = func() time.Time { return waiter.started.Add(150 * time.Second) }

	waiter.Tick()

	if !strings.Contains(out.String(), "(2m30s)") {
		t.Errorf("want minutes and seconds, got %q", out.String())
	}
}

func TestWaiterTurnsItsSpinnerAndHoldsTheInterval(t *testing.T) {
	var out bytes.Buffer

	waiter := NewWaiter(&out, "installing")
	waiter.now = at(time.Now(), redrawInterval)

	for range 4 {
		waiter.Tick()
	}

	// every frame of the spinner, in order, one per redraw
	for _, frame := range spinnerFrames {
		if !strings.Contains(out.String(), string(frame)+" installing") {
			t.Errorf("want the frame %q drawn, got %q", string(frame), out.String())
		}
	}

	// a tick too soon after one that drew is skipped
	before := out.Len()
	waiter.now = func() time.Time { return waiter.lastDraw }
	waiter.Tick()
	if out.Len() != before {
		t.Errorf("a tick inside the interval should draw nothing, got %q", out.String()[before:])
	}
}

func TestWaiterEndsItsLineOnlyWhenItDrewOne(t *testing.T) {
	var drawn, never bytes.Buffer

	waiter := NewWaiter(&drawn, "installing")
	waiter.now = at(time.Now(), redrawInterval)
	waiter.Tick()
	waiter.Done()

	if !strings.HasSuffix(drawn.String(), "\n") {
		t.Errorf("a drawn waiter should end its line, got %q", drawn.String())
	}

	quiet := NewWaiter(&never, "installing")
	quiet.Done()

	if never.Len() != 0 {
		t.Errorf("a waiter that drew nothing should end nothing, got %q", never.String())
	}
}

func TestNilWaiterDrawsNothing(t *testing.T) {
	var nothing *Waiter

	nothing.Tick()
	nothing.Done()
}

// Add and Done run on two goroutines in a real upload: net/http writes a request body on one
// of its own, so the reader Wrap returns is read there while the command that started the
// upload waits on another. This is that shape, and the suite is run under -race.
func TestBarAddsAndEndsFromTwoGoroutines(t *testing.T) {
	bar := New(io.Discard, 1<<20, "app.jar")

	adding, added := make(chan struct{}), make(chan struct{})

	go func() {
		defer close(added)
		close(adding)
		for range 100_000 {
			bar.Add(1)
		}
	}()

	<-adding
	bar.Done()
	<-added
}

// A read still in flight when the line is closed must draw nothing more. The frame it would
// draw lands on top of what the command printed next, which is the error saying why the
// upload was refused - the very case that leaves a body half written.
func TestBarDrawsNothingAfterItsLineIsClosed(t *testing.T) {
	var out bytes.Buffer

	bar := New(&out, 100, "app.jar")
	bar.now = at(time.Now(), redrawInterval)

	bar.Add(10)
	bar.Done()

	closed := out.String()
	bar.Add(10)

	if out.String() != closed {
		t.Errorf("a late read should draw nothing, got %q after %q", out.String(), closed)
	}
}

// Done is deferred by the upload and called again by hand on the paths that print, so it has
// to end the line once however often it is called.
func TestBarEndsItsLineOnlyOnce(t *testing.T) {
	var out bytes.Buffer

	bar := New(&out, 100, "app.jar")
	bar.now = at(time.Now(), redrawInterval)

	bar.Add(100)
	bar.Done()
	bar.Done()

	if count := strings.Count(out.String(), "\n"); count != 1 {
		t.Errorf("the line should be ended once, got %d newlines in %q", count, out.String())
	}
}
