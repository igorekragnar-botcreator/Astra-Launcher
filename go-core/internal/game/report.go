package game

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"time"
)

// WriteReport stores the diagnostic as JSON and the full captured log next to
// it: <dir>/astra-<session>-<timestamp>.json and .log. The Diagnostic is
// updated with both paths so the caller can show them in the UI.
func WriteReport(dir string, d *Diagnostic, all []string) error {
	if dir == "" {
		return errors.New("game: empty crash report directory")
	}
	if d == nil {
		return errors.New("game: nil diagnostic")
	}
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	stamp := time.Now().Format("20060102-150405")
	base := "astra-" + stamp
	if d.SessionID != "" {
		base = "astra-" + sanitizeFileComponent(d.SessionID) + "-" + stamp
	}
	d.ReportFile = filepath.Join(dir, base+".json")
	d.LogFile = filepath.Join(dir, base+".log")
	data, err := json.MarshalIndent(d, "", "  ")
	if err != nil {
		return err
	}
	if err := os.WriteFile(d.ReportFile, data, 0o644); err != nil {
		return err
	}
	if len(all) > 0 {
		content := strings.Join(all, "\n") + "\n"
		if err := os.WriteFile(d.LogFile, []byte(content), 0o644); err != nil {
			return err
		}
	}
	return nil
}

func sanitizeFileComponent(s string) string {
	var b strings.Builder
	for _, r := range s {
		switch {
		case r >= 'a' && r <= 'z', r >= 'A' && r <= 'Z', r >= '0' && r <= '9', r == '-', r == '_':
			b.WriteRune(r)
		default:
			b.WriteByte('_')
		}
	}
	if b.Len() == 0 {
		return "session"
	}
	return b.String()
}
