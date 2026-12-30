package game

import "sync"

// Ring is a fixed-capacity FIFO of log lines. It keeps the tail of the game
// output in memory so crash diagnostics do not depend on the log file.
type Ring struct {
	mu    sync.Mutex
	buf   []string
	start int
	count int
}

// NewRing creates a ring holding at most capacity lines (default 4000).
func NewRing(capacity int) *Ring {
	if capacity <= 0 {
		capacity = 4000
	}
	return &Ring{buf: make([]string, capacity)}
}

// Add appends a line, overwriting the oldest one when full.
func (r *Ring) Add(line string) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.count < len(r.buf) {
		r.buf[(r.start+r.count)%len(r.buf)] = line
		r.count++
		return
	}
	r.buf[r.start] = line
	r.start = (r.start + 1) % len(r.buf)
}

// Lines returns a copy of the buffered lines, oldest first.
func (r *Ring) Lines() []string {
	r.mu.Lock()
	defer r.mu.Unlock()
	out := make([]string, 0, r.count)
	for i := 0; i < r.count; i++ {
		out = append(out, r.buf[(r.start+i)%len(r.buf)])
	}
	return out
}

// Len returns the number of buffered lines.
func (r *Ring) Len() int {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.count
}
