package game

import (
	"archive/zip"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestWriteBundleRedactsTokensAndPackagesCrashReports(t *testing.T) {
	dir := t.TempDir()
	logPath := filepath.Join(dir, "latest.log")
	secret := "eyJhbGciOiJIUzI1NiJ9.abcdefghijklmnopqrstuvwxyz.ABCD1234efgh5678ijkl"
	logContent := "--accessToken " + secret + "\nAuthorization: Bearer " + secret + "\npassword=supersecret123\n"
	if err := os.WriteFile(logPath, []byte(logContent), 0o644); err != nil {
		t.Fatal(err)
	}
	crashDir := filepath.Join(dir, "crash-reports")
	if err := os.MkdirAll(crashDir, 0o755); err != nil {
		t.Fatal(err)
	}
	crash := filepath.Join(crashDir, "crash-2026-12-31.txt")
	if err := os.WriteFile(crash, []byte("---- Minecraft Crash Report ----\n--accessToken "+secret+"\n"), 0o644); err != nil {
		t.Fatal(err)
	}

	res, err := WriteBundle(BundleRequest{
		OutputDir: filepath.Join(dir, "out"),
		LogFile:   logPath,
		CrashDir:  crashDir,
		ExtraFiles: []BundleExtra{{
			Name:    "device.txt",
			Content: "renderer=Zink\naccessToken=" + secret,
		}},
	})
	if err != nil {
		t.Fatal(err)
	}
	if res.Redactions < 4 {
		t.Errorf("redactions = %d, want >= 4", res.Redactions)
	}
	r, err := zip.OpenReader(res.ZIPPath)
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	found := map[string]string{}
	for _, f := range r.File {
		rc, err := f.Open()
		if err != nil {
			t.Fatal(err)
		}
		buf := make([]byte, f.UncompressedSize64)
		_, _ = rc.Read(buf)
		_ = rc.Close()
		found[f.Name] = string(buf)
	}
	for _, required := range []string{"logs/latest.log", "crash-reports/crash-2026-12-31.txt", "device.txt", "manifest.json"} {
		if _, ok := found[required]; !ok {
			t.Errorf("missing archive entry %q; got %v", required, found)
		}
	}
	for name, content := range found {
		if strings.Contains(content, secret) {
			t.Errorf("entry %q leaked access token", name)
		}
		if strings.Contains(content, "supersecret123") {
			t.Errorf("entry %q leaked password", name)
		}
	}
	if !strings.Contains(found["logs/latest.log"], "***") {
		t.Error("expected masked placeholder in log")
	}
}

func TestRedactForLog(t *testing.T) {
	got := RedactForLog("Bearer eyJhbGciOiJIUzI1NiJ9.abcdefghijklmnopqrstuvwxyz.ABCD1234efgh5678ijkl")
	if strings.Contains(got, "abcdefghijklmnop") || !strings.Contains(got, "***") {
		t.Errorf("RedactForLog = %q", got)
	}
}
