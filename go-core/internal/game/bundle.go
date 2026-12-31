package game

import (
	"archive/zip"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"time"
)

// BundleRequest describes a one-file diagnostic export.
type BundleRequest struct {
	OutputDir    string          `json:"outputDir"`
	LogFile      string          `json:"logFile,omitempty"`
	CrashDir     string          `json:"crashDir,omitempty"`
	CrashFiles   []string        `json:"crashFiles,omitempty"`
	ExtraFiles   []BundleExtra   `json:"extraFiles,omitempty"`
	Diagnosis    json.RawMessage `json:"diagnosis,omitempty"`
	MaxCrashLogs int             `json:"maxCrashLogs,omitempty"`
}

// BundleExtra adds an arbitrary named text file to the archive.
type BundleExtra struct {
	Name    string `json:"name"`
	Content string `json:"content"`
}

// BundleResult is returned to the UI so the exact ZIP can be shared.
type BundleResult struct {
	ZIPPath    string   `json:"zipPath"`
	Bytes      int64    `json:"bytes"`
	Files      []string `json:"files"`
	Redactions int      `json:"redactions"`
}

var secretPatterns = []struct {
	re *regexp.Regexp
}{
	// Minecraft launch arguments and JSON fields that carry session tokens.
	{regexp.MustCompile(`(?i)(--accessToken|--auth_session|"accessToken"\s*:|"access_token"\s*:|accessToken=)(\s*["']?)([A-Za-z0-9._~+/=-]{12,})`)},
	// Authorization headers and OAuth client secrets.
	{regexp.MustCompile(`(?i)(authorization\s*:\s*(?:bearer\s+)?|x-auth-token\s*:\s*|client_secret\s*[=:]\s*)([A-Za-z0-9._~+/=-]{12,})`)},
	// JWTs (Microsoft / Yggdrasil / authlib-injector).
	{regexp.MustCompile(`eyJ[A-Za-z0-9_-]{12,}\.[A-Za-z0-9_-]{12,}\.[A-Za-z0-9_-]{8,}`)},
	// Passwords in URLs or config lines.
	{regexp.MustCompile(`(?i)(password\s*[=:]\s*)([^\s"',;]{4,})`)},
}

func redactText(s string) (string, int) {
	count := 0
	for _, p := range secretPatterns {
		s = p.re.ReplaceAllStringFunc(s, func(match string) string {
			sub := p.re.FindStringSubmatch(match)
			if len(sub) >= 4 && sub[3] != "" {
				count++
				return sub[1] + sub[2] + "***"
			}
			if len(sub) == 3 && sub[2] != "" {
				count++
				return sub[1] + "***"
			}
			if len(sub) <= 2 {
				count++
				return "***"
			}
			return match
		})
	}
	return s, count
}

// WriteBundle packages the launcher log, recent crash reports, optional
// diagnosis and device metadata into a single ZIP, redacting credentials.
func WriteBundle(req BundleRequest) (*BundleResult, error) {
	if strings.TrimSpace(req.OutputDir) == "" {
		return nil, errors.New("game: empty bundle output directory")
	}
	if err := os.MkdirAll(req.OutputDir, 0o755); err != nil {
		return nil, err
	}
	maxCrash := req.MaxCrashLogs
	if maxCrash <= 0 {
		maxCrash = 5
	}

	type entry struct {
		name string
		data []byte
	}
	var entries []entry
	redactions := 0
	addText := func(name, text string) {
		clean, n := redactText(text)
		redactions += n
		entries = append(entries, entry{name: safeEntryName(name), data: []byte(clean)})
	}
	addFile := func(name, filePath string) {
		data, err := os.ReadFile(filePath)
		if err != nil || len(data) == 0 {
			return
		}
		clean, n := redactText(string(data))
		redactions += n
		entries = append(entries, entry{name: safeEntryName(name), data: []byte(clean)})
	}

	if req.LogFile != "" {
		addFile("logs/latest.log", req.LogFile)
	}
	for _, f := range req.CrashFiles {
		if f == "" {
			continue
		}
		addFile("crash-reports/"+filepath.Base(f), f)
	}
	if req.CrashDir != "" {
		matches, _ := filepath.Glob(filepath.Join(req.CrashDir, "*"))
		var files []string
		for _, f := range matches {
			info, err := os.Stat(f)
			if err == nil && info.Mode().IsRegular() {
				files = append(files, f)
			}
		}
		sort.Slice(files, func(i, j int) bool {
			ti, _ := os.Stat(files[i])
			tj, _ := os.Stat(files[j])
			if ti == nil || tj == nil {
				return files[i] > files[j]
			}
			return ti.ModTime().After(tj.ModTime())
		})
		if len(files) > maxCrash {
			files = files[:maxCrash]
		}
		seen := map[string]bool{}
		for _, f := range files {
			name := "crash-reports/" + filepath.Base(f)
			if seen[name] {
				continue
			}
			seen[name] = true
			addFile(name, f)
		}
	}
	for _, extra := range req.ExtraFiles {
		addText(extra.Name, extra.Content)
	}
	if len(req.Diagnosis) > 0 {
		addText("diagnosis.json", string(req.Diagnosis))
	}

	stamp := time.Now().Format("20060102-150405")
	zipPath := filepath.Join(req.OutputDir, "astra-diagnostic-"+stamp+".zip")
	f, err := os.Create(zipPath)
	if err != nil {
		return nil, err
	}
	zw := zip.NewWriter(f)
	names := make([]string, 0, len(entries)+1)
	for _, e := range entries {
		w, err := zw.Create(e.name)
		if err != nil {
			_ = zw.Close()
			_ = f.Close()
			_ = os.Remove(zipPath)
			return nil, err
		}
		if _, err := w.Write(e.data); err != nil {
			_ = zw.Close()
			_ = f.Close()
			_ = os.Remove(zipPath)
			return nil, err
		}
		names = append(names, e.name)
	}
	manifest, _ := json.MarshalIndent(map[string]any{
		"product":    "AstraGo",
		"createdAt":  time.Now().UTC().Format(time.RFC3339),
		"redactions": redactions,
		"files":      names,
		"note":       "Access tokens, bearer credentials and passwords were masked before packaging.",
	}, "", "  ")
	if w, err := zw.Create("manifest.json"); err == nil {
		_, _ = w.Write(manifest)
		names = append(names, "manifest.json")
	}
	if err := zw.Close(); err != nil {
		_ = f.Close()
		_ = os.Remove(zipPath)
		return nil, err
	}
	info, err := f.Stat()
	closeErr := f.Close()
	if err != nil {
		return nil, err
	}
	if closeErr != nil {
		return nil, closeErr
	}
	return &BundleResult{ZIPPath: zipPath, Bytes: info.Size(), Files: names, Redactions: redactions}, nil
}

func safeEntryName(name string) string {
	n := strings.ReplaceAll(strings.TrimSpace(name), "\\", "/")
	n = path.Clean("/" + n)
	n = strings.TrimPrefix(n, "/")
	if n == "" || n == "." {
		return "unnamed.txt"
	}
	return n
}

// RedactForLog masks secrets in a single line before showing it in the UI.
func RedactForLog(s string) string {
	out, _ := redactText(s)
	return out
}

// BundleErrorText formats an error without leaking credentials.
func BundleErrorText(err error) string {
	if err == nil {
		return ""
	}
	return fmt.Sprintf("%s", RedactForLog(err.Error()))
}
