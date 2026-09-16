// Package progress shows how far a long transfer has got, for the person watching it happen.
//
// It draws to stderr and never to stdout, because a bar is not what a command answers. And it
// draws only when stderr is a terminal, so a run in a pipeline or a build log is exactly as
// quiet as it was before - see [IsTerminal].
package progress

import (
	"fmt"
	"io"
	"os"
	"strings"
	"sync"
	"time"
)

const (
	// barWidth is how many cells the meter itself is. Fixed, rather than read from the
	// terminal: asking costs an ioctl and a dependency, and the line is short enough to fit
	// in any window a person works in.
	barWidth = 30

	// redrawInterval is how often the line is rewritten. Fast enough to look live, slow
	// enough that a fast transfer does not spend its time drawing.
	redrawInterval = 100 * time.Millisecond
)

// IsTerminal reports whether [out] is a terminal, which is the only place a bar belongs.
//
// A pipe, a file and a build log are all not terminals, and a carriage return would leave
// them holding every frame of the animation. Anything that is not an [os.File] cannot be one
// either, which is what a test writing into a buffer gets.
func IsTerminal(out io.Writer) bool {
	file, isFile := out.(*os.File)
	if !isFile {
		return false
	}

	info, err := file.Stat()
	if err != nil {
		return false
	}
	return info.Mode()&os.ModeCharDevice != 0
}

// Bar is one line that is rewritten as a transfer goes on.
//
// A nil *Bar is a bar that draws nothing, and every method takes one. That is what a caller
// without a terminal, or one told --no-progress, holds - so nothing has to be turned off
// twice.
//
// Every method may be called from any goroutine, and [Bar.Add] and [Bar.Done] from two at
// once. They are: net/http writes a request body on a goroutine of its own, so the reader
// [Bar.Wrap] returns is read there while the command that started the upload is on its own
// goroutine. A server that answers before the body is sent - which is what a refused upload
// does - returns that command from Do while the write is still going.
type Bar struct {
	out   io.Writer
	total int64
	label string

	// now is swapped by tests, so a drawn line does not depend on how fast the test ran.
	now func() time.Time

	// mutex guards everything below, for the two goroutines described above.
	mutex    sync.Mutex
	done     int64
	started  time.Time
	lastDraw time.Time
	drawn    bool

	// finished is set by [Bar.Done]. A read still in flight must not draw another frame
	// after the line was closed: that frame would land on top of whatever the command
	// printed next, which is the error saying why the upload was refused.
	finished bool
}

// New starts a bar for a transfer of [total] bytes, named [label].
//
// A total of zero or less is nothing to measure, so it answers a bar that draws nothing.
func New(out io.Writer, total int64, label string) *Bar {
	if total <= 0 {
		return nil
	}

	now := time.Now
	return &Bar{out: out, total: total, label: label, now: now, started: now()}
}

// Wrap counts what is read from [reader], which is what moves the bar. The returned reader
// hands on everything unchanged, so it can sit under anything that reads.
func (b *Bar) Wrap(reader io.Reader) io.Reader {
	if b == nil {
		return reader
	}
	return &countingReader{reader: reader, bar: b}
}

// Add records [n] more bytes transferred, and redraws if it is time to.
func (b *Bar) Add(n int64) {
	if b == nil {
		return
	}

	b.mutex.Lock()
	defer b.mutex.Unlock()

	// The line is closed, so there is nothing left to draw on.
	if b.finished {
		return
	}

	b.done += n
	if b.done > b.total {
		b.done = b.total
	}

	// The last byte is always drawn, so the line a reader is left looking at while the
	// server stores the upload says 100% rather than whatever the last tick caught.
	if b.done == b.total || b.now().Sub(b.lastDraw) >= redrawInterval {
		b.draw()
	}
}

// Done ends the line the bar has been rewriting, so what is printed next starts on its own.
// It is safe to call whether the transfer finished or failed half way, and more than once.
func (b *Bar) Done() {
	if b == nil {
		return
	}

	b.mutex.Lock()
	defer b.mutex.Unlock()

	if b.finished {
		return
	}
	b.finished = true

	if b.drawn {
		fmt.Fprintln(b.out)
	}
}

// draw rewrites the line. The caller holds [Bar.mutex].
func (b *Bar) draw() {
	b.lastDraw = b.now()
	b.drawn = true

	filled := int(int64(barWidth) * b.done / b.total)
	meter := strings.Repeat("=", filled) + strings.Repeat(" ", barWidth-filled)
	percent := 100 * b.done / b.total

	// The transfer is over but the command is not: the server hashes and stores what it was
	// sent before it answers, and a line frozen at 100% with a rate on it reads as a hang.
	tail := rate(b.done, b.now().Sub(b.started))
	if b.done == b.total {
		tail = "storing..."
	}

	fmt.Fprintf(b.out, "\r%s [%s] %3d%%  %s / %s  %s",
		b.label, meter, percent, Bytes(b.done), Bytes(b.total), tail)
}

// countingReader tells the bar what was read on the way through.
type countingReader struct {
	reader io.Reader
	bar    *Bar
}

func (c *countingReader) Read(into []byte) (int, error) {
	read, err := c.reader.Read(into)
	c.bar.Add(int64(read))
	return read, err
}

// rate renders how fast the transfer has been, over the whole of it rather than the last
// moment: what a reader wants from it is when this will end, and an average answers that
// where a sample jumps about.
func rate(done int64, elapsed time.Duration) string {
	if elapsed <= 0 {
		return ""
	}
	return Bytes(int64(float64(done)/elapsed.Seconds())) + "/s"
}

// Bytes renders a size the way a person reads one, in powers of 1024.
func Bytes(count int64) string {
	const unit = 1024

	if count < unit {
		return fmt.Sprintf("%d B", count)
	}

	value, exponent := float64(count)/unit, 0
	for value >= unit && exponent < 3 {
		value /= unit
		exponent++
	}
	return fmt.Sprintf("%.1f %ciB", value, "KMGT"[exponent])
}

// Waiter is a line that says something is still happening, for a wait whose end cannot be
// measured.
//
// A bar needs a total. An ansible run on the far side has none, and neither has a handshake
// that may never come, so this says what is being waited for and how long it has been going.
// That is what separates slow from stuck, which is the only question a reader has while they
// wait.
//
// A nil *Waiter draws nothing, as a nil [Bar] does.
type Waiter struct {
	out   io.Writer
	label string

	// now is swapped by tests, so what is drawn does not depend on how fast the test ran.
	now func() time.Time

	started  time.Time
	lastDraw time.Time
	frame    int
	drawn    bool
}

// spinnerFrames is what turns while the wait goes on. Plain ascii, like the meter of a [Bar]:
// a terminal that cannot draw a box-drawing character is rarer than it was, but nothing here
// is worth the risk of a line of question marks.
const spinnerFrames = `|/-\`

// NewWaiter starts a waiter for something happening elsewhere, named [label].
func NewWaiter(out io.Writer, label string) *Waiter {
	now := time.Now
	return &Waiter{out: out, label: label, now: now, started: now()}
}

// Tick redraws the line if it is time to, and is called as often as a caller likes.
func (w *Waiter) Tick() {
	if w == nil {
		return
	}

	at := w.now()
	if w.drawn && at.Sub(w.lastDraw) < redrawInterval {
		return
	}

	w.lastDraw = at
	w.drawn = true

	fmt.Fprintf(w.out, "\r%c %s (%s)", spinnerFrames[w.frame%len(spinnerFrames)], w.label,
		elapsed(at.Sub(w.started)))
	w.frame++
}

// Done ends the line the waiter has been rewriting, whether what it waited for arrived or
// failed.
func (w *Waiter) Done() {
	if w == nil || !w.drawn {
		return
	}
	fmt.Fprintln(w.out)
}

// elapsed renders how long the wait has been going, in the units a person waiting reads: the
// seconds up to a minute, and minutes and seconds after that.
func elapsed(since time.Duration) string {
	seconds := int(since.Seconds())
	if seconds < 60 {
		return fmt.Sprintf("%ds", seconds)
	}
	return fmt.Sprintf("%dm%02ds", seconds/60, seconds%60)
}
