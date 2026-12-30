package game

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"
)

func TestRing(t *testing.T) {
	r := NewRing(3)
	for i := 0; i < 5; i++ {
		r.Add(fmt.Sprintf("l%d", i))
	}
	got := r.Lines()
	if len(got) != 3 || got[0] != "l2" || got[1] != "l3" || got[2] != "l4" {
		t.Fatalf("Lines = %v", got)
	}
	if r.Len() != 3 {
		t.Errorf("Len = %d", r.Len())
	}
	one := NewRing(1)
	one.Add("a")
	one.Add("b")
	if got := one.Lines(); len(got) != 1 || got[0] != "b" {
		t.Errorf("ring(1) = %v", got)
	}
	if def := NewRing(0); len(def.buf) != 4000 {
		t.Errorf("default capacity = %d", len(def.buf))
	}
}

func TestClassify(t *testing.T) {
	lines := func(s ...string) []string { return s }
	cases := []struct {
		name     string
		lines    []string
		exit     int
		wantNil  bool
		category string
	}{
		{"clean exit", lines("[12:00:00] [main/INFO]: Stopping!"), 0, true, ""},
		{"oom", lines("[12:00:00] [Render thread/ERROR]: java.lang.OutOfMemoryError: Java heap space"), 1, false, CategoryOutOfMemory},
		{"native crash", lines("A fatal error has been detected by the Java Runtime Environment:", "#  SIGSEGV (0xb) at pc=0x0000007f"), 134, false, CategoryNativeCrash},
		{"graphics", lines("GLFW error 65542: Failed to create GL context"), 1, false, CategoryGraphics},
		{"java exception", lines("---- Minecraft Crash Report ----", "java.lang.NullPointerException: Cannot invoke foo"), 1, false, CategoryJavaException},
		{"killed 137", lines("some output without markers"), 137, false, CategoryKilled},
		{"killed -1", lines("some output"), -1, false, CategoryKilled},
		{"unknown", lines("bye"), 3, false, CategoryUnknown},
	}
	for _, tc := range cases {
		d := Classify(tc.lines, tc.exit)
		if tc.wantNil {
			if d != nil {
				t.Errorf("%s: expected nil, got %+v", tc.name, d)
			}
			continue
		}
		if d == nil {
			t.Errorf("%s: expected diagnostic", tc.name)
			continue
		}
		if d.Category != tc.category {
			t.Errorf("%s: category = %q, want %q", tc.name, d.Category, tc.category)
		}
		if d.Summary == "" || len(d.Hints) == 0 {
			t.Errorf("%s: missing summary or hints: %+v", tc.name, d)
		}
		if d.ExitCode != tc.exit {
			t.Errorf("%s: exit code = %d", tc.name, d.ExitCode)
		}
	}
}

func TestClassifyExtractsCrashReport(t *testing.T) {
	lines := []string{
		"[12:00:00] [main/INFO]: Loading",
		"---- Minecraft Crash Report ----",
		"Time: 2026-12-30",
		"java.lang.RuntimeException: boom",
		"---- END OF CRASH REPORT ----",
	}
	d := Classify(lines, 1)
	if d == nil {
		t.Fatal("expected diagnostic")
	}
	if !strings.Contains(d.CrashReport, "---- Minecraft Crash Report ----") || !strings.Contains(d.CrashReport, "RuntimeException: boom") {
		t.Errorf("CrashReport = %q", d.CrashReport)
	}
	if len(d.Tail) != len(lines) {
		t.Errorf("Tail len = %d, want %d", len(d.Tail), len(lines))
	}
	if len(d.Signatures) == 0 {
		t.Error("expected at least one signature")
	}
}

func TestWriteReport(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "crash-reports")
	d := &Diagnostic{SessionID: "s/1", ExitCode: 1, Category: CategoryJavaException, Summary: "boom", Timestamp: "2026-12-30T00:00:00Z"}
	lines := []string{"line one", "line two"}
	if err := WriteReport(dir, d, lines); err != nil {
		t.Fatal(err)
	}
	if d.ReportFile == "" || d.LogFile == "" {
		t.Fatalf("paths not set: %+v", d)
	}
	if !strings.Contains(filepath.Base(d.ReportFile), "s_1") {
		t.Errorf("session id not sanitized: %s", d.ReportFile)
	}
	data, err := os.ReadFile(d.ReportFile)
	if err != nil {
		t.Fatal(err)
	}
	var back Diagnostic
	if err := json.Unmarshal(data, &back); err != nil {
		t.Fatal(err)
	}
	if back.Category != CategoryJavaException || back.ExitCode != 1 {
		t.Errorf("round trip = %+v", back)
	}
	logData, err := os.ReadFile(d.LogFile)
	if err != nil {
		t.Fatal(err)
	}
	if string(logData) != "line one\nline two\n" {
		t.Errorf("log = %q", logData)
	}
	if err := WriteReport("", d, lines); err == nil {
		t.Error("expected error for empty dir")
	}
	if err := WriteReport(dir, nil, lines); err == nil {
		t.Error("expected error for nil diagnostic")
	}
}

// TestHelperProcess is not a real test: it is the fake "java" process the
// session tests launch by re-executing the test binary.
func TestHelperProcess(t *testing.T) {
	if os.Getenv("GO_WANT_HELPER_PROCESS") != "1" {
		return
	}
	switch os.Getenv("HELPER_MODE") {
	case "ok":
		fmt.Println("Hello from fake game")
		os.Exit(0)
	case "oom":
		fmt.Println("[12:00:00] [Render thread/ERROR]: java.lang.OutOfMemoryError: Java heap space")
		os.Exit(1)
	case "crash":
		fmt.Println("---- Minecraft Crash Report ----")
		fmt.Println("java.lang.RuntimeException: boom")
		os.Exit(1)
	case "sleep":
		fmt.Println("sleeping")
		time.Sleep(60 * time.Second)
		os.Exit(0)
	}
	os.Exit(0)
}

type eventCollector struct {
	mu     sync.Mutex
	events []Event
}

func (c *eventCollector) add(ev Event) {
	c.mu.Lock()
	c.events = append(c.events, ev)
	c.mu.Unlock()
}

func (c *eventCollector) snapshot() []Event {
	c.mu.Lock()
	defer c.mu.Unlock()
	out := make([]Event, len(c.events))
	copy(out, c.events)
	return out
}

func (c *eventCollector) find(typ string) *Event {
	c.mu.Lock()
	defer c.mu.Unlock()
	for i := range c.events {
		if c.events[i].Type == typ {
			ev := c.events[i]
			return &ev
		}
	}
	return nil
}

func (c *eventCollector) hasLine(substr string) bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	for _, ev := range c.events {
		if ev.Type == "log" && strings.Contains(ev.Line, substr) {
			return true
		}
	}
	return false
}

func startHelper(t *testing.T, mode string, dir string, col *eventCollector) *Session {
	t.Helper()
	exe, err := os.Executable()
	if err != nil {
		t.Fatal(err)
	}
	s, err := Start(Spec{
		ID:       "test-" + mode,
		JavaPath: exe,
		Args:     []string{"-test.run=TestHelperProcess"},
		Dir:      dir,
		Env:      []string{"GO_WANT_HELPER_PROCESS=1", "HELPER_MODE=" + mode},
		LogFile:  filepath.Join(dir, "logs", "latest.log"),
		CrashDir: filepath.Join(dir, "crash-reports"),
		Emit:     col.add,
	})
	if err != nil {
		t.Fatalf("Start: %v", err)
	}
	return s
}

func waitDone(t *testing.T, s *Session) {
	t.Helper()
	select {
	case <-s.Done():
	case <-time.After(30 * time.Second):
		_ = s.Kill()
		t.Fatal("session did not finish in time")
	}
}

func TestSessionCleanExit(t *testing.T) {
	dir := t.TempDir()
	col := &eventCollector{}
	s := startHelper(t, "ok", dir, col)
	waitDone(t, s)

	if s.ExitCode() != 0 {
		t.Errorf("ExitCode = %d", s.ExitCode())
	}
	if s.Diagnostic() != nil {
		t.Errorf("Diagnostic = %+v, want nil", s.Diagnostic())
	}
	if s.Pid() == 0 {
		t.Error("Pid = 0")
	}
	if col.find("started") == nil {
		t.Error("missing started event")
	}
	if col.find("exit") == nil {
		t.Error("missing exit event")
	}
	if col.find("crash") != nil {
		t.Error("unexpected crash event")
	}
	if !col.hasLine("Hello from fake game") {
		t.Errorf("log events = %+v", col.snapshot())
	}
	if tail := s.Tail(5); len(tail) == 0 || !strings.Contains(strings.Join(tail, "\n"), "Hello from fake game") {
		t.Errorf("Tail = %v", tail)
	}
	logData, err := os.ReadFile(filepath.Join(dir, "logs", "latest.log"))
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(string(logData), "Hello from fake game") {
		t.Errorf("log file = %q", logData)
	}
}

func TestSessionCrashProducesReport(t *testing.T) {
	dir := t.TempDir()
	col := &eventCollector{}
	s := startHelper(t, "crash", dir, col)
	waitDone(t, s)

	if s.ExitCode() != 1 {
		t.Errorf("ExitCode = %d, want 1", s.ExitCode())
	}
	ev := col.find("crash")
	if ev == nil || ev.Crash == nil {
		t.Fatalf("missing crash event: %+v", col.snapshot())
	}
	if ev.Crash.Category != CategoryJavaException {
		t.Errorf("category = %q", ev.Crash.Category)
	}
	if !strings.Contains(ev.Crash.CrashReport, "RuntimeException: boom") {
		t.Errorf("crash report = %q", ev.Crash.CrashReport)
	}
	d := s.Diagnostic()
	if d == nil {
		t.Fatal("Diagnostic() = nil")
	}
	for _, p := range []string{d.ReportFile, d.LogFile} {
		if p == "" {
			t.Fatalf("report paths missing: %+v", d)
		}
		if _, err := os.Stat(p); err != nil {
			t.Errorf("stat %s: %v", p, err)
		}
	}
	data, err := os.ReadFile(d.ReportFile)
	if err != nil {
		t.Fatal(err)
	}
	var back Diagnostic
	if err := json.Unmarshal(data, &back); err != nil {
		t.Fatal(err)
	}
	if back.SessionID != "test-crash" || back.Category != CategoryJavaException {
		t.Errorf("report json = %+v", back)
	}
}

func TestSessionOutOfMemory(t *testing.T) {
	dir := t.TempDir()
	col := &eventCollector{}
	s := startHelper(t, "oom", dir, col)
	waitDone(t, s)
	ev := col.find("crash")
	if ev == nil || ev.Crash == nil || ev.Crash.Category != CategoryOutOfMemory {
		t.Fatalf("crash event = %+v", ev)
	}
}

func TestSessionKill(t *testing.T) {
	dir := t.TempDir()
	col := &eventCollector{}
	s := startHelper(t, "sleep", dir, col)
	if err := s.Kill(); err != nil {
		t.Fatalf("Kill: %v", err)
	}
	waitDone(t, s)
	if s.ExitCode() == 0 {
		t.Errorf("ExitCode = 0 after Kill")
	}
	if ev := col.find("exit"); ev == nil {
		t.Error("missing exit event after Kill")
	}
}
