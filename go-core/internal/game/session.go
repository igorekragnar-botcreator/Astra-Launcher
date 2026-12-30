package game

import (
	"bytes"
	"errors"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

const maxLineBytes = 16 * 1024

// Event is what a Session reports to the launcher: started, log, exit, crash.
type Event struct {
	Type      string      `json:"type"` // started | log | exit | crash
	SessionID string      `json:"sessionId,omitempty"`
	PID       int         `json:"pid,omitempty"`
	Stream    string      `json:"stream,omitempty"` // stdout | stderr
	Line      string      `json:"line,omitempty"`
	ExitCode  *int        `json:"exitCode,omitempty"`
	Crash     *Diagnostic `json:"crash,omitempty"`
}

// Spec describes how to start the java process.
type Spec struct {
	ID        string
	JavaPath  string
	Args      []string
	Dir       string
	Env       []string // extra KEY=VALUE pairs appended to the inherited environment
	LogFile   string   // optional: full combined log is written here (truncated on start)
	CrashDir  string   // optional: crash diagnostics are written here
	RingLines int      // optional: how many lines to keep in memory (default 4000)
	Emit      func(Event)
}

// Session is a running (or finished) game process.
type Session struct {
	spec   Spec
	cmd    *exec.Cmd
	ring   *Ring
	stdin  io.WriteCloser
	log    *os.File
	logMu  sync.Mutex
	done   chan struct{}
	once   sync.Once
	exited int
	diag   *Diagnostic
}

// Start launches java and begins streaming stdout/stderr. The returned session
// reports "started", "log", "crash" (when the exit looks like a failure) and
// finally "exit" events through Spec.Emit. Emit may be called from several
// goroutines and must be safe for concurrent use.
func Start(spec Spec) (*Session, error) {
	if strings.TrimSpace(spec.JavaPath) == "" {
		return nil, errors.New("game: empty java path")
	}
	if spec.Emit == nil {
		spec.Emit = func(Event) {}
	}
	s := &Session{
		spec: spec,
		ring: NewRing(spec.RingLines),
		done: make(chan struct{}),
	}
	cmd := exec.Command(spec.JavaPath, spec.Args...)
	cmd.Dir = spec.Dir
	cmd.Env = append(os.Environ(), spec.Env...)
	if spec.LogFile != "" {
		if err := os.MkdirAll(filepath.Dir(spec.LogFile), 0o755); err == nil {
			if f, err := os.OpenFile(spec.LogFile, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o644); err == nil {
				s.log = f
			}
		}
	}
	stdoutSink := newLineSink(s, "stdout")
	stderrSink := newLineSink(s, "stderr")
	cmd.Stdout = stdoutSink
	cmd.Stderr = stderrSink
	stdin, err := cmd.StdinPipe()
	if err != nil {
		s.closeLog()
		return nil, err
	}
	s.stdin = stdin
	if err := cmd.Start(); err != nil {
		s.closeLog()
		return nil, err
	}
	s.cmd = cmd
	s.emit(Event{Type: "started", SessionID: spec.ID, PID: cmd.Process.Pid})
	go s.wait(stdoutSink, stderrSink)
	return s, nil
}

func (s *Session) wait(sinks ...*lineSink) {
	err := s.cmd.Wait()
	for _, sink := range sinks {
		sink.Flush()
	}
	code := 0
	if err != nil {
		var exitErr *exec.ExitError
		if errors.As(err, &exitErr) {
			code = exitErr.ExitCode()
		} else {
			code = -1
		}
	}
	s.exited = code
	lines := s.ring.Lines()
	if code != 0 {
		if d := Classify(lines, code); d != nil {
			d.SessionID = s.spec.ID
			if s.spec.CrashDir != "" {
				_ = WriteReport(s.spec.CrashDir, d, lines)
			}
			if d.LogFile == "" && s.spec.LogFile != "" {
				d.LogFile = s.spec.LogFile
			}
			s.diag = d
			s.emit(Event{Type: "crash", SessionID: s.spec.ID, ExitCode: &code, Crash: d})
		}
	}
	s.emit(Event{Type: "exit", SessionID: s.spec.ID, ExitCode: &code})
	s.closeLog()
	close(s.done)
}

func (s *Session) emit(ev Event) {
	if s.spec.Emit != nil {
		s.spec.Emit(ev)
	}
}

func (s *Session) handleLine(stream, line string) {
	if len(line) > maxLineBytes {
		line = line[:maxLineBytes] + " ...[truncated]"
	}
	s.ring.Add(line)
	s.logMu.Lock()
	if s.log != nil {
		_, _ = s.log.WriteString(line + "\n")
	}
	s.logMu.Unlock()
	s.emit(Event{Type: "log", SessionID: s.spec.ID, Stream: stream, Line: line})
}

func (s *Session) closeLog() {
	s.logMu.Lock()
	defer s.logMu.Unlock()
	if s.log != nil {
		_ = s.log.Close()
		s.log = nil
	}
}

// Stop asks the game to shut down the same way the vanilla server does: it
// writes "stop\n" to stdin, then escalates to SIGINT and finally SIGKILL if
// the process is still alive after grace (+3s for the interrupt).
func (s *Session) Stop(grace time.Duration) {
	if grace <= 0 {
		grace = 10 * time.Second
	}
	s.once.Do(func() {
		select {
		case <-s.done:
			return
		default:
		}
		if s.stdin != nil {
			_, _ = io.WriteString(s.stdin, "stop\n")
		}
		go func() {
			select {
			case <-s.done:
				return
			case <-time.After(grace):
			}
			if s.cmd != nil && s.cmd.Process != nil {
				_ = s.cmd.Process.Signal(os.Interrupt)
			}
			select {
			case <-s.done:
				return
			case <-time.After(3 * time.Second):
			}
			_ = s.Kill()
		}()
	})
}

// Kill terminates the process immediately.
func (s *Session) Kill() error {
	if s.cmd == nil || s.cmd.Process == nil {
		return nil
	}
	err := s.cmd.Process.Kill()
	if errors.Is(err, os.ErrProcessDone) {
		return nil
	}
	return err
}

// Done is closed when the process has exited and the final events were emitted.
func (s *Session) Done() <-chan struct{} { return s.done }

// ExitCode is valid after Done is closed.
func (s *Session) ExitCode() int { return s.exited }

// Diagnostic returns the crash diagnostic, or nil when the session exited cleanly.
func (s *Session) Diagnostic() *Diagnostic { return s.diag }

// Pid returns the process id, or 0 when the process was not started.
func (s *Session) Pid() int {
	if s.cmd != nil && s.cmd.Process != nil {
		return s.cmd.Process.Pid
	}
	return 0
}

// Tail returns the last n captured log lines.
func (s *Session) Tail(n int) []string {
	return tailLines(s.ring.Lines(), n)
}

// lineSink splits a byte stream into lines and forwards them to the session.
// It never returns an error so io.Copy in os/exec keeps draining the pipe.
type lineSink struct {
	mu     sync.Mutex
	buf    []byte
	s      *Session
	stream string
}

func newLineSink(s *Session, stream string) *lineSink {
	return &lineSink{s: s, stream: stream}
}

func (w *lineSink) Write(p []byte) (int, error) {
	w.mu.Lock()
	defer w.mu.Unlock()
	w.buf = append(w.buf, p...)
	for {
		i := bytes.IndexByte(w.buf, '\n')
		if i < 0 {
			break
		}
		line := strings.TrimRight(string(w.buf[:i]), "\r")
		w.buf = w.buf[i+1:]
		w.s.handleLine(w.stream, line)
	}
	if len(w.buf) > maxLineBytes {
		// A single huge line without a newline: flush what we have.
		w.s.handleLine(w.stream, string(w.buf))
		w.buf = w.buf[:0]
	}
	return len(p), nil
}

func (w *lineSink) Flush() {
	w.mu.Lock()
	defer w.mu.Unlock()
	if len(w.buf) > 0 {
		w.s.handleLine(w.stream, strings.TrimRight(string(w.buf), "\r\n"))
		w.buf = w.buf[:0]
	}
}
