package installer

import (
	"archive/zip"
	"context"
	"crypto/sha1"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"strings"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

// Event is emitted for every processor step.
type Event struct {
	Type     string `json:"type"` // "processor_start" | "processor_log" | "processor_done"
	Index    int    `json:"index,omitempty"`
	Total    int    `json:"total,omitempty"`
	Main     string `json:"main,omitempty"`
	Line     string `json:"line,omitempty"`
	ExitCode int    `json:"exitCode,omitempty"`
}

// Options configures Run.
type Options struct {
	JavaPath            string
	LibrariesDir        string
	InstallerJar        string
	WorkDir             string // scratch directory for "/data/..." entries extracted from the installer jar
	Profile             *Profile
	Side                string // "client" (default) or "server"
	Emit                func(Event)
	DryRun              bool // resolve commands without spawning Java
	SkipCompletedOutput bool // skip processors whose declared outputs already match SHA1
}

// PlannedCommand is one resolved processor invocation. Used by the Android
// launcher to hand exact JVM args to its own isolated :jvm service.
type PlannedCommand struct {
	Index   int               `json:"index"`
	Main    string            `json:"main"`
	Args    []string          `json:"args"`
	Outputs map[string]string `json:"outputs,omitempty"`
}

// Result summarises a Run call.
type Result struct {
	Ran      int              `json:"ran"`
	Skipped  int              `json:"skipped"`
	Verified int              `json:"verified"`
	Log      []string         `json:"log,omitempty"`
	Commands []PlannedCommand `json:"commands,omitempty"`
}

// runCommand is swapped in tests to capture invocations instead of spawning java.
var runCommand = func(ctx context.Context, dir, name string, args []string, onLine func(string)) (int, error) {
	cmd := exec.CommandContext(ctx, name, args...)
	cmd.Dir = dir
	cmd.Env = os.Environ()
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return -1, err
	}
	stderr, err := cmd.StderrPipe()
	if err != nil {
		return -1, err
	}
	if err := cmd.Start(); err != nil {
		return -1, err
	}
	done := make(chan struct{}, 2)
	pump := func(r io.Reader) {
		defer func() { done <- struct{}{} }()
		buf := make([]byte, 0, 4096)
		tmp := make([]byte, 1024)
		for {
			n, err := r.Read(tmp)
			if n > 0 {
				buf = append(buf, tmp[:n]...)
				for {
					i := strings.IndexByte(string(buf), '\n')
					if i < 0 {
						break
					}
					if onLine != nil {
						onLine(strings.TrimRight(string(buf[:i]), "\r"))
					}
					buf = buf[i+1:]
				}
			}
			if err != nil {
				if len(buf) > 0 && onLine != nil {
					onLine(string(buf))
				}
				return
			}
		}
	}
	go pump(stdout)
	go pump(stderr)
	<-done
	<-done
	err = cmd.Wait()
	code := 0
	if err != nil {
		var ee *exec.ExitError
		if errors.As(err, &ee) {
			code = ee.ExitCode()
		} else {
			code = -1
		}
	}
	return code, err
}

// Run executes every processor of the profile that applies to the side.
// Processors are run in profile order; each must exit with code 0 and produce
// its declared outputs (SHA1 checked when the profile provides one).
func Run(ctx context.Context, opts Options) (*Result, error) {
	if opts.Profile == nil {
		return nil, errors.New("installer: nil profile")
	}
	if strings.TrimSpace(opts.JavaPath) == "" {
		return nil, errors.New("installer: java path is empty")
	}
	if strings.TrimSpace(opts.LibrariesDir) == "" {
		return nil, errors.New("installer: libraries directory is empty")
	}
	side := strings.ToLower(strings.TrimSpace(opts.Side))
	if side == "" {
		side = "client"
	}
	workDir := opts.WorkDir
	if workDir == "" {
		dir, err := os.MkdirTemp("", "astra-installer-*")
		if err != nil {
			return nil, err
		}
		defer os.RemoveAll(dir)
		workDir = dir
	}
	if err := os.MkdirAll(workDir, 0o755); err != nil {
		return nil, err
	}
	res := &Result{}
	total := len(opts.Profile.Processors)
	for i, proc := range opts.Profile.Processors {
		if len(proc.Sides) > 0 && !containsFold(proc.Sides, side) {
			res.Skipped++
			continue
		}
		jarPath := filepath.Join(opts.LibrariesDir, filepath.FromSlash(mavenPath(proc.Jar)))
		mainClass, err := readMainClass(jarPath)
		if err != nil {
			return res, fmt.Errorf("installer: processor %d (%s): %w", i, proc.Jar, err)
		}
		if mainClass == "" {
			return res, fmt.Errorf("installer: processor %d (%s): no Main-Class in manifest", i, proc.Jar)
		}
		classpath := []string{jarPath}
		for _, cp := range proc.Classpath {
			classpath = append(classpath, filepath.Join(opts.LibrariesDir, filepath.FromSlash(mavenPath(cp))))
		}
		args := make([]string, 0, len(proc.Args))
		for _, raw := range proc.Args {
			val, err := resolveArg(raw, opts.Profile, side, opts.LibrariesDir, opts.InstallerJar, workDir)
			if err != nil {
				return res, fmt.Errorf("installer: processor %d arg %q: %w", i, raw, err)
			}
			args = append(args, val)
		}
		if opts.Emit != nil {
			opts.Emit(Event{Type: "processor_start", Index: i, Total: total, Main: mainClass})
		}
		argv := append([]string{"-cp", strings.Join(classpath, string(os.PathListSeparator)), mainClass}, args...)
		if opts.DryRun || opts.SkipCompletedOutput {
			if len(proc.Outputs) > 0 {
				ok := true
				for key, want := range proc.Outputs {
					want = strings.ToLower(strings.TrimSpace(want))
					if want == "" || strings.Contains(want, "{") || len(want) != 40 {
						ok = false
						break
					}
					got, err := fileSHA1(outputPath(key, opts.LibrariesDir, workDir))
					if err != nil || !strings.EqualFold(got, want) {
						ok = false
						break
					}
				}
				if ok {
					res.Skipped++
					continue
				}
			}
		}
		if opts.DryRun {
			res.Commands = append(res.Commands, PlannedCommand{
				Index:   i,
				Main:    mainClass,
				Args:    argv,
				Outputs: proc.Outputs,
			})
			continue
		}
		code, runErr := runCommand(ctx, workDir, opts.JavaPath, argv, func(line string) {
			res.Log = append(res.Log, line)
			if opts.Emit != nil {
				opts.Emit(Event{Type: "processor_log", Index: i, Line: line})
			}
		})
		if opts.Emit != nil {
			opts.Emit(Event{Type: "processor_done", Index: i, Total: total, Main: mainClass, ExitCode: code})
		}
		if runErr != nil || code != 0 {
			if runErr == nil {
				runErr = fmt.Errorf("exit code %d", code)
			}
			return res, fmt.Errorf("installer: processor %d (%s) failed: %w", i, mainClass, runErr)
		}
		res.Ran++
		verified, err := verifyOutputs(proc.Outputs, opts.LibrariesDir, workDir)
		if err != nil {
			return res, fmt.Errorf("installer: processor %d (%s) outputs: %w", i, mainClass, err)
		}
		res.Verified += verified
	}
	return res, nil
}

// resolveArg expands one processor argument:
//   - "[group:artifact:version[:classifier][@ext]]" -> path under the libraries dir
//   - "{KEY}" -> profile data value for the side, which itself can be a maven
//     coordinate ("[...]"), a quoted literal ("'...'"), an installer jar entry
//     ("/data/...") or a plain literal
//   - anything else -> literal
func resolveArg(arg string, p *Profile, side, libsDir, installerJar, workDir string) (string, error) {
	trimmed := strings.TrimSpace(arg)
	if strings.HasPrefix(trimmed, "[") && strings.HasSuffix(trimmed, "]") {
		return filepath.Join(libsDir, filepath.FromSlash(mavenPath(trimmed[1:len(trimmed)-1]))), nil
	}
	if strings.HasPrefix(trimmed, "{") && strings.HasSuffix(trimmed, "}") {
		key := trimmed[1 : len(trimmed)-1]
		var value string
		if dv, ok := p.Data[key]; ok {
			if side == "server" {
				value = dv.Server
			} else {
				value = dv.Client
			}
		} else if key == "SIDE" {
			value = side
		} else {
			return "", fmt.Errorf("unknown data key %q", key)
		}
		return resolveValue(value, libsDir, installerJar, workDir)
	}
	return arg, nil
}

func resolveValue(value, libsDir, installerJar, workDir string) (string, error) {
	v := strings.TrimSpace(value)
	switch {
	case strings.HasPrefix(v, "[") && strings.HasSuffix(v, "]"):
		return filepath.Join(libsDir, filepath.FromSlash(mavenPath(v[1:len(v)-1]))), nil
	case len(v) >= 2 && strings.HasPrefix(v, "'") && strings.HasSuffix(v, "'"):
		return v[1 : len(v)-1], nil
	case strings.HasPrefix(v, "/"):
		if installerJar == "" {
			return "", fmt.Errorf("entry %q needs an installer jar", v)
		}
		return ExtractJarEntry(installerJar, v, workDir)
	default:
		return v, nil
	}
}

func verifyOutputs(outputs map[string]string, libsDir, workDir string) (int, error) {
	verified := 0
	for key, want := range outputs {
		want = strings.ToLower(strings.TrimSpace(want))
		if want == "" || strings.Contains(want, "{") || len(want) != 40 {
			continue // not a literal SHA1 (may be a {DATA_KEY} reference): nothing to check
		}
		path := outputPath(key, libsDir, workDir)
		got, err := fileSHA1(path)
		if err != nil {
			return verified, fmt.Errorf("output %q missing: %w", key, err)
		}
		if !strings.EqualFold(got, want) {
			return verified, fmt.Errorf("output %q sha1 mismatch: got %s want %s", key, got, want)
		}
		verified++
	}
	return verified, nil
}

func outputPath(key, libsDir, workDir string) string {
	clean := strings.TrimPrefix(filepath.ToSlash(strings.TrimSpace(key)), "/")
	if c, err := manifest.ParseCoord(clean); err == nil {
		return filepath.Join(libsDir, filepath.FromSlash(c.Path()))
	}
	if filepath.IsAbs(key) {
		return filepath.Clean(key)
	}
	p := filepath.Join(workDir, filepath.FromSlash(clean))
	if _, err := os.Stat(p); err == nil {
		return p
	}
	return filepath.Join(libsDir, filepath.FromSlash(clean))
}

func mavenPath(coord string) string {
	c, err := manifest.ParseCoord(strings.TrimSpace(coord))
	if err != nil {
		return strings.ReplaceAll(strings.TrimSpace(coord), ":", "/")
	}
	return c.Path()
}

func readMainClass(jarPath string) (string, error) {
	r, err := zip.OpenReader(jarPath)
	if err != nil {
		return "", fmt.Errorf("open processor jar: %w", err)
	}
	defer r.Close()
	for _, f := range r.File {
		if strings.EqualFold(f.Name, "META-INF/MANIFEST.MF") {
			data, err := readZipFile(f)
			if err != nil {
				return "", err
			}
			return manifestMainClass(string(data)), nil
		}
	}
	return "", nil
}

// manifestMainClass parses "Main-Class" from a JAR manifest, unfolding the
// 72-byte continuation lines.
func manifestMainClass(mf string) string {
	mf = strings.ReplaceAll(mf, "\r\n", "\n")
	var lines []string
	for _, l := range strings.Split(mf, "\n") {
		if strings.HasPrefix(l, " ") && len(lines) > 0 {
			lines[len(lines)-1] += l[1:]
			continue
		}
		lines = append(lines, l)
	}
	for _, l := range lines {
		k, v, ok := strings.Cut(l, ":")
		if ok && strings.EqualFold(strings.TrimSpace(k), "Main-Class") {
			return strings.TrimSpace(v)
		}
	}
	return ""
}

func fileSHA1(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := sha1.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}

func containsFold(list []string, want string) bool {
	for _, v := range list {
		if strings.EqualFold(strings.TrimSpace(v), want) {
			return true
		}
	}
	return false
}

func writeFile(path string, data []byte) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	return os.WriteFile(path, data, 0o644)
}
