package game

import (
	"fmt"
	"strings"
	"time"
)

// Crash categories reported to the launcher UI.
const (
	CategoryOutOfMemory   = "out_of_memory"
	CategoryNativeCrash   = "native_crash"
	CategoryGraphics      = "graphics"
	CategoryJavaException = "java_exception"
	CategoryKilled        = "killed"
	CategoryUnknown       = "unknown"
)

// Diagnostic is the structured result of analysing a finished game session.
// It is serialised to JSON and shown in the launcher's crash screen.
type Diagnostic struct {
	SessionID   string   `json:"sessionId"`
	Timestamp   string   `json:"timestamp"`
	ExitCode    int      `json:"exitCode"`
	Category    string   `json:"category"`
	Summary     string   `json:"summary"`
	Signatures  []string `json:"signatures,omitempty"`
	Hints       []string `json:"hints,omitempty"`
	CrashReport string   `json:"crashReport,omitempty"`
	Tail        []string `json:"tail,omitempty"`
	LogFile     string   `json:"logFile,omitempty"`
	ReportFile  string   `json:"reportFile,omitempty"`
}

type signature struct {
	name     string
	patterns []string
}

// Classify inspects the captured log lines and the exit code of a session.
// It returns nil when the process exited cleanly and nothing looks like a
// crash. The rules are ordered by specificity: the first category that
// matches wins.
func Classify(lines []string, exitCode int) *Diagnostic {
	text := strings.ToLower(strings.Join(lines, "\n"))
	has := func(subs ...string) bool {
		for _, s := range subs {
			if strings.Contains(text, s) {
				return true
			}
		}
		return false
	}
	d := &Diagnostic{
		Timestamp: time.Now().UTC().Format(time.RFC3339),
		ExitCode:  exitCode,
	}
	var sigs []signature
	addSig := func(name string, patterns ...string) {
		for _, p := range patterns {
			if strings.Contains(text, p) {
				sigs = append(sigs, signature{name: name, patterns: []string{p}})
				break
			}
		}
	}

	switch {
	case has("java.lang.outofmemoryerror", "outofmemoryerror: java heap space", "outofmemoryerror: unable to create native thread"):
		d.Category = CategoryOutOfMemory
		addSig("oom", "java.lang.outofmemoryerror", "outofmemoryerror: java heap space", "outofmemoryerror: unable to create native thread")
		d.Summary = "Java heap exhausted (OutOfMemoryError)"
		d.Hints = []string{
			"Raise the maximum heap (Xmx) if the device has free RAM",
			"Lower render distance and simulation distance",
			"Try the minimal or low_latency GC profile",
		}
	case has("exception_access_violation", "a fatal error has been detected by the java runtime environment", "hs_err_pid", "sigsegv", "sigbus", "segmentation fault"):
		d.Category = CategoryNativeCrash
		addSig("native", "exception_access_violation", "a fatal error has been detected by the java runtime environment", "hs_err_pid", "sigsegv", "sigbus", "segmentation fault")
		d.Summary = "Native crash (JVM, renderer or graphics driver)"
		d.Hints = []string{
			"Try another renderer or context bridge (GL4ES / LTW / Mesa / AstraGL)",
			"Disable experimental native modules (Mojo, AstraGL) for this version",
			"Attach the hs_err log if the JVM managed to write one",
		}
	case has("gl_invalid", "egl_bad_", "failed to create gl", "failed to create window", "glfw error", "unable to create context", "libgl4es", "libosmesa", "osmesa_gl"):
		d.Category = CategoryGraphics
		addSig("graphics", "gl_invalid", "egl_bad_", "failed to create gl", "failed to create window", "glfw error", "unable to create context", "libgl4es", "libosmesa", "osmesa_gl")
		d.Summary = "Graphics stack failure (EGL / OpenGL / renderer)"
		d.Hints = []string{
			"Switch the renderer or context bridge in the version settings",
			"Make sure the Mesa / GL4ES libraries for arm64-v8a are bundled",
			"Lower the resolution or disable VSync and shaders",
		}
	}

	if d.Category == "" {
		switch {
		case exitCode == 0:
			return nil
		case has("---- minecraft crash report ----", "exception in thread", "modloadingexception", "fabricloader", "caused by:", "java.lang."):
			d.Category = CategoryJavaException
			addSig("java", "---- minecraft crash report ----", "exception in thread", "modloadingexception", "fabricloader", "caused by:")
			d.Summary = "Unhandled Java exception"
			d.Hints = []string{
				"Read the crash report below",
				"Remove recently added mods or try launching without mods",
				"Check that the Java version matches the one the loader requires",
			}
		case exitCode == 137 || exitCode == -1 || exitCode == 143 || exitCode == 134 || exitCode == 139:
			d.Category = CategoryKilled
			addSig("signal", "sigkill", "sigterm", "sigabrt", "sigsegv")
			d.Summary = fmt.Sprintf("Game process terminated abnormally (exit code %d)", exitCode)
			d.Hints = []string{
				"Exit code 137 or -1 often means Android's low-memory killer stopped the game: lower Xmx or close background apps",
				"Check the end of the log for a native crash",
			}
		default:
			d.Category = CategoryUnknown
			d.Summary = fmt.Sprintf("Game exited with code %d", exitCode)
			d.Hints = []string{"Inspect the attached log tail"}
		}
	}

	for _, s := range sigs {
		d.Signatures = append(d.Signatures, s.name+":"+s.patterns[0])
	}
	if report, ok := extractCrashReport(lines); ok {
		d.CrashReport = report
	}
	d.Tail = tailLines(lines, 80)
	return d
}

func extractCrashReport(lines []string) (string, bool) {
	const start = "---- Minecraft Crash Report ----"
	const maxLines = 160
	idx := -1
	for i, l := range lines {
		if strings.Contains(l, start) {
			idx = i
			break
		}
	}
	if idx < 0 {
		return "", false
	}
	end := idx + maxLines
	if end > len(lines) {
		end = len(lines)
	}
	return strings.Join(lines[idx:end], "\n"), true
}

func tailLines(lines []string, n int) []string {
	if n <= 0 || len(lines) == 0 {
		return nil
	}
	if len(lines) > n {
		lines = lines[len(lines)-n:]
	}
	out := make([]string, len(lines))
	copy(out, lines)
	return out
}
