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
type Bar struct {
	out   io.Writer
	total int64
	label string

	// now is swapped by tests, so a drawn line does not depend on how fast the test ran.
	now func() time.Time

	done     int64
	started  time.Time
	lastDraw time.Time
	drawn    bool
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
// It is safe to call whether the transfer finished or failed half way.
func (b *Bar) Done() {
	if b == nil || !b.drawn {
		return
	}
	fmt.Fprintln(b.out)
}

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
