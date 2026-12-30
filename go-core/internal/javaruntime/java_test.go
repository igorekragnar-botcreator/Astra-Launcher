package javaruntime

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestMajorOf(t *testing.T) {
	cases := map[string]int{
		"1.8.0_411": 8,
		"1.8":       8,
		"11.0.22":   11,
		"17":        17,
		"17.0.9+8":  17,
		"21.0.5":    21,
		"v22.0.1":   22,
		"garbage":   0,
		"":          0,
	}
	for in, want := range cases {
		if got := MajorOf(in); got != want {
			t.Errorf("MajorOf(%q) = %d, want %d", in, got, want)
		}
	}
}

func TestParseReleaseFile(t *testing.T) {
	content := "IMPLEMENTOR=\"Eclipse Adoptium\"\nJAVA_VERSION=\"21.0.5\"\r\nOS_ARCH=\"aarch64\"\nOS_NAME=\"Linux\"\n# comment\nBROKEN\n"
	props := ParseReleaseFile(content)
	if props["JAVA_VERSION"] != "21.0.5" {
		t.Errorf("JAVA_VERSION = %q", props["JAVA_VERSION"])
	}
	if props["OS_ARCH"] != "aarch64" || props["OS_NAME"] != "Linux" {
		t.Errorf("props = %v", props)
	}
	if _, ok := props["BROKEN"]; ok {
		t.Error("line without '=' must be ignored")
	}
}

func TestParseVersionOutput(t *testing.T) {
	cases := []struct {
		out       string
		wantVer   string
		wantMajor int
		wantErr   bool
	}{
		{`openjdk version "21.0.5" 2024-10-15`, "21.0.5", 21, false},
		{`java version "1.8.0_411"`, "1.8.0_411", 8, false},
		{"openjdk version \"17.0.9\" 2023-10-17 LTS\nOpenJDK Runtime Environment", "17.0.9", 17, false},
		{"nonsense", "", 0, true},
	}
	for _, tc := range cases {
		ver, major, err := ParseVersionOutput(tc.out)
		if tc.wantErr {
			if err == nil {
				t.Errorf("ParseVersionOutput(%q): expected error", tc.out)
			}
			continue
		}
		if err != nil || ver != tc.wantVer || major != tc.wantMajor {
			t.Errorf("ParseVersionOutput(%q) = (%q, %d, %v)", tc.out, ver, major, err)
		}
	}
}

func TestInspectReleaseFile(t *testing.T) {
	root := t.TempDir()
	home := filepath.Join(root, "java-runtime-delta")
	if err := os.MkdirAll(filepath.Join(home, "bin"), 0o755); err != nil {
		t.Fatal(err)
	}
	release := "JAVA_VERSION=\"21.0.5\"\nOS_ARCH=\"aarch64\"\nOS_NAME=\"Linux\"\n"
	if err := os.WriteFile(filepath.Join(home, "release"), []byte(release), 0o644); err != nil {
		t.Fatal(err)
	}
	info, err := Inspect(home)
	if err != nil {
		t.Fatal(err)
	}
	if info.Major != 21 || info.Version != "21.0.5" || info.Arch != "aarch64" || info.Source != "release" {
		t.Errorf("info = %+v", info)
	}
	if info.Component != "java-runtime-delta" {
		t.Errorf("Component = %q", info.Component)
	}
	if !strings.HasSuffix(filepath.ToSlash(info.JavaPath), "bin/java") {
		t.Errorf("JavaPath = %q", info.JavaPath)
	}
}

func TestInspectRejectsEmptyHome(t *testing.T) {
	if _, err := Inspect(""); err == nil {
		t.Error("expected error for empty home")
	}
	if _, err := Inspect(t.TempDir()); err == nil {
		t.Error("expected error for directory without java")
	}
}

func TestSelect(t *testing.T) {
	candidates := []Info{
		{Component: "jre8", Major: 8, Arch: "arm", Version: "1.8.0_411"},
		{Component: "java-runtime-gamma", Major: 17, Arch: "aarch64", Version: "17.0.9"},
		{Component: "java-runtime-delta", Major: 21, Arch: "aarch64", Version: "21.0.5"},
	}
	info, err := Select(candidates, 21, "java-runtime-delta", "arm64")
	if err != nil || info.Component != "java-runtime-delta" {
		t.Fatalf("exact = %+v, %v", info, err)
	}
	info, err = Select(candidates, 17, "", "arm64")
	if err != nil || info.Component != "java-runtime-gamma" {
		t.Fatalf("17 = %+v, %v", info, err)
	}
	// Java 17 can run a version that asks for 16 (no exact match).
	info, err = Select(candidates, 16, "", "arm64")
	if err != nil || info.Major != 17 {
		t.Fatalf("16 -> newer = %+v, %v", info, err)
	}
	// The arm-only jre8 is filtered out on arm64, so 8 is served by the smallest newer runtime.
	info, err = Select(candidates, 8, "", "arm64")
	if err != nil || info.Major != 17 {
		t.Fatalf("8 on arm64 = %+v, %v", info, err)
	}
	if _, err := Select(candidates, 25, "", "arm64"); err == nil {
		t.Error("expected error when nothing is new enough")
	}
	if _, err := Select(candidates, 21, "", "x86"); err == nil {
		t.Error("expected error for unsupported arch")
	}
	if _, err := Select(nil, 21, "", "arm64"); err == nil {
		t.Error("expected error for empty candidate list")
	}
}

func TestStoreScan(t *testing.T) {
	root := t.TempDir()
	makeRuntime := func(name, version, arch string) {
		home := filepath.Join(root, name)
		if err := os.MkdirAll(filepath.Join(home, "bin"), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(home, "bin", "java"), []byte("#!/bin/sh\n"), 0o755); err != nil {
			t.Fatal(err)
		}
		release := "JAVA_VERSION=\"" + version + "\"\nOS_ARCH=\"" + arch + "\"\nOS_NAME=\"Linux\"\n"
		if err := os.WriteFile(filepath.Join(home, "release"), []byte(release), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	makeRuntime("java-runtime-gamma", "17.0.9", "aarch64")
	makeRuntime("java-runtime-delta", "21.0.5", "aarch64")
	// Not a runtime: no bin/java.
	if err := os.MkdirAll(filepath.Join(root, "junk"), 0o755); err != nil {
		t.Fatal(err)
	}
	store := &Store{Root: root}
	list, err := store.Scan()
	if err != nil {
		t.Fatal(err)
	}
	if len(list) != 2 {
		t.Fatalf("Scan returned %d runtimes: %+v", len(list), list)
	}
	if list[0].Major != 21 || list[1].Major != 17 {
		t.Errorf("Scan must be sorted newest first: %+v", list)
	}
	info, err := Select(list, 21, "", "arm64")
	if err != nil || info.Component != "java-runtime-delta" {
		t.Fatalf("Select = %+v, %v", info, err)
	}
}

func TestIndexPick(t *testing.T) {
	raw := `{
	  "java-runtime-gamma": {
	    "linux": [
	      {"manifest": {"sha1": "g17", "size": 10, "url": "https://example.invalid/g17.json"}, "version": {"name": "17.0.9", "released": "2023-10-17"}},
	      {"manifest": {"sha1": "g17b", "size": 11, "url": "https://example.invalid/g17b.json"}, "version": {"name": "17.0.10", "released": "2024-01-16"}}
	    ],
	    "windows-x64": [
	      {"manifest": {"sha1": "gw", "size": 12, "url": "https://example.invalid/gw.json"}, "version": {"name": "17.0.10", "released": "2024-01-16"}}
	    ]
	  },
	  "java-runtime-delta": {
	    "linux": [
	      {"manifest": {"sha1": "d21", "size": 13, "url": "https://example.invalid/d21.json"}, "version": {"name": "21.0.5", "released": "2024-10-15"}}
	    ]
	  }
	}`
	idx, err := ParseIndex([]byte(raw))
	if err != nil {
		t.Fatal(err)
	}
	entry, err := idx.Pick("java-runtime-gamma", PlatformLinux)
	if err != nil {
		t.Fatal(err)
	}
	if entry.Version.Name != "17.0.10" || entry.Manifest.SHA1 != "g17b" {
		t.Errorf("newest gamma = %+v", entry)
	}
	entry, err = idx.Pick("java-runtime-delta", "linux")
	if err != nil || entry.Manifest.SHA1 != "d21" {
		t.Errorf("delta = %+v, %v", entry, err)
	}
	if _, err := idx.Pick("java-runtime-delta", "windows-x64"); err == nil {
		t.Error("expected error for missing platform")
	}
	if _, err := idx.Pick("unknown", "linux"); err == nil {
		t.Error("expected error for unknown component")
	}
	if got := idx.Components(); len(got) != 2 || got[0] != "java-runtime-delta" {
		t.Errorf("Components = %v", got)
	}
	if _, err := ParseIndex([]byte(`{}`)); err == nil {
		t.Error("expected error for empty index")
	}
}
