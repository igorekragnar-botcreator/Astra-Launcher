package installer

import (
	"archive/zip"
	"bytes"
	"context"
	"crypto/sha1"
	"encoding/hex"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func makeJar(t *testing.T, files map[string]string) string {
	t.Helper()
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	for name, content := range files {
		w, err := zw.Create(name)
		if err != nil {
			t.Fatal(err)
		}
		if _, err := w.Write([]byte(content)); err != nil {
			t.Fatal(err)
		}
	}
	if err := zw.Close(); err != nil {
		t.Fatal(err)
	}
	path := filepath.Join(t.TempDir(), "test.jar")
	if err := os.WriteFile(path, buf.Bytes(), 0o644); err != nil {
		t.Fatal(err)
	}
	return path
}

func sha1Hex(s string) string {
	h := sha1.Sum([]byte(s))
	return hex.EncodeToString(h[:])
}

func TestParseProfile(t *testing.T) {
	raw := `{
	  "spec": 1,
	  "profile": "v1",
	  "version": "1.20.1-forge-47.2.0",
	  "minecraft": "1.20.1",
	  "json": "/version.json",
	  "data": {
	    "MOJMAPS": {"client": "[net.minecraft:client:1.20.1:mappings@txt]", "server": "[net.minecraft:server:1.20.1:mappings@txt]"},
	    "SIDE": {"client": "client", "server": "server"},
	    "LEGACY": "plain-value"
	  },
	  "processors": [
	    {"sides": ["server"], "jar": "net.minecraftforge:installertools:1.3.2", "classpath": [], "args": ["--task", "MCP_DATA"], "outputs": {}},
	    {"jar": "net.minecraftforge:binarypatcher:1.1.1", "classpath": ["net.minecraftforge:installertools:1.3.2"], "args": ["--output", "{BINPATCH}"], "outputs": {"net.minecraftforge:forge:1.20.1-47.2.0:client": "{BINPATCH}"}}
	  ]
	}`
	p, err := ParseProfile([]byte(raw))
	if err != nil {
		t.Fatal(err)
	}
	if p.Spec != 1 || p.Minecraft != "1.20.1" || len(p.Processors) != 2 {
		t.Fatalf("profile = %+v", p)
	}
	if p.Data["MOJMAPS"].Client != "[net.minecraft:client:1.20.1:mappings@txt]" {
		t.Errorf("MOJMAPS client = %q", p.Data["MOJMAPS"].Client)
	}
	if p.Data["LEGACY"].Client != "plain-value" || p.Data["LEGACY"].Server != "plain-value" {
		t.Errorf("LEGACY = %+v", p.Data["LEGACY"])
	}
	if _, err := ParseProfile([]byte(`{}`)); err == nil {
		t.Error("expected error for empty profile")
	}
	if _, err := ParseProfile([]byte(`{"processors":[{"args":[]}]}`)); err == nil {
		t.Error("expected error for processor without jar")
	}
	if _, err := ParseProfile([]byte(`{bad`)); err == nil {
		t.Error("expected error for broken json")
	}
}

func TestReadInstallerJar(t *testing.T) {
	jar := makeJar(t, map[string]string{
		"install_profile.json": `{"spec":1,"minecraft":"1.20.1","processors":[]}`,
		"version.json":         `{"id":"1.20.1-forge-47.2.0"}`,
		"data/client.lzma":     "binary-patch",
	})
	profile, version, err := ReadInstallerJar(jar)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(string(profile), "1.20.1") || !strings.Contains(string(version), "forge") {
		t.Errorf("profile=%s version=%s", profile, version)
	}
	legacy := makeJar(t, map[string]string{"install_profile.json": `{"install":{},"versionInfo":{"id":"1.12.2-forge"}}`})
	_, version, err = ReadInstallerJar(legacy)
	if err != nil {
		t.Fatal(err)
	}
	if version != nil {
		t.Errorf("legacy installer must not report a version.json, got %s", version)
	}
	if _, _, err := ReadInstallerJar(makeJar(t, map[string]string{"a.txt": "x"})); err == nil {
		t.Error("expected error when install_profile.json is missing")
	}
}

func TestResolveArg(t *testing.T) {
	jar := makeJar(t, map[string]string{"data/client.lzma": "binary-patch"})
	work := t.TempDir()
	libs := filepath.Join(t.TempDir(), "libraries")
	p := &Profile{Data: map[string]DataValue{
		"MOJMAPS":  {Client: "[net.minecraft:client:1.20.1:mappings@txt]", Server: "[net.minecraft:server:1.20.1:mappings@txt]"},
		"SIDE":     {Client: "client", Server: "server"},
		"BINPATCH": {Client: "/data/client.lzma", Server: "/data/client.lzma"},
		"QUOTED":   {Client: "'literal value'"},
	}}
	cases := []struct {
		arg  string
		side string
		want string
	}{
		{"[net.minecraftforge:installertools:1.3.2]", "client", filepath.Join(libs, "net", "minecraftforge", "installertools", "1.3.2", "installertools-1.3.2.jar")},
		{"{MOJMAPS}", "client", filepath.Join(libs, "net", "minecraft", "client", "1.20.1", "client-1.20.1-mappings.txt")},
		{"{MOJMAPS}", "server", filepath.Join(libs, "net", "minecraft", "server", "1.20.1", "server-1.20.1-mappings.txt")},
		{"{SIDE}", "server", "server"},
		{"{QUOTED}", "client", "literal value"},
		{"--task", "client", "--task"},
		{"", "client", ""},
	}
	for _, tc := range cases {
		got, err := resolveArg(tc.arg, p, tc.side, libs, jar, work)
		if err != nil || got != tc.want {
			t.Errorf("resolveArg(%q, %s) = (%q, %v), want %q", tc.arg, tc.side, got, err, tc.want)
		}
	}
	// "/data/..." entries are extracted from the installer jar.
	got, err := resolveArg("{BINPATCH}", p, "client", libs, jar, work)
	if err != nil {
		t.Fatal(err)
	}
	data, err := os.ReadFile(got)
	if err != nil || string(data) != "binary-patch" {
		t.Fatalf("extracted = %q, err=%v", data, err)
	}
	if _, err := resolveArg("{UNKNOWN}", p, "client", libs, jar, work); err == nil {
		t.Error("expected error for unknown data key")
	}
}

func TestManifestMainClass(t *testing.T) {
	mf := "Manifest-Version: 1.0\r\nMain-Class: com.example.proc.\r\n Main\r\nImplementation-Title: x\r\n"
	if got := manifestMainClass(mf); got != "com.example.proc.Main" {
		t.Errorf("main class = %q", got)
	}
	if got := manifestMainClass("Manifest-Version: 1.0\n"); got != "" {
		t.Errorf("expected empty main class, got %q", got)
	}
}

func TestRunProcessorsWithFakeJava(t *testing.T) {
	libs := filepath.Join(t.TempDir(), "libraries")
	write := func(rel, content string) string {
		p := filepath.Join(libs, filepath.FromSlash(rel))
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte(content), 0o644); err != nil {
			t.Fatal(err)
		}
		return p
	}
	// processor jars with Main-Class manifests
	jarBytes := func(main string) string {
		var buf bytes.Buffer
		zw := zip.NewWriter(&buf)
		w, _ := zw.Create("META-INF/MANIFEST.MF")
		_, _ = w.Write([]byte("Manifest-Version: 1.0\nMain-Class: " + main + "\n"))
		_ = zw.Close()
		return buf.String()
	}
	write("net/minecraftforge/installertools/1.3.2/installertools-1.3.2.jar", jarBytes("net.minecraftforge.installertools.ConsoleTool"))
	write("net/minecraftforge/binarypatcher/1.1.1/binarypatcher-1.1.1.jar", jarBytes("net.minecraftforge.binarypatcher.ConsoleTool"))

	outContent := "patched-client"
	outputPath := filepath.Join(libs, "com", "example", "patched", "1.0", "patched-1.0.jar")

	var calls [][]string
	orig := runCommand
	runCommand = func(ctx context.Context, dir, name string, args []string, onLine func(string)) (int, error) {
		calls = append(calls, append([]string{name}, args...))
		onLine("fake processor output")
		if len(calls) == 1 {
			if err := os.MkdirAll(filepath.Dir(outputPath), 0o755); err != nil {
				return -1, err
			}
			if err := os.WriteFile(outputPath, []byte(outContent), 0o644); err != nil {
				return -1, err
			}
		}
		return 0, nil
	}
	defer func() { runCommand = orig }()

	profile := &Profile{
		Minecraft: "1.20.1",
		Data: map[string]DataValue{
			"MOJMAPS":  {Client: "[net.minecraft:client:1.20.1:mappings@txt]"},
			"BINPATCH": {Client: "'patch'"},
		},
		Processors: []Processor{
			{Sides: []string{"server"}, Jar: "net.minecraftforge:installertools:1.3.2", Args: []string{"--task", "MCP_DATA"}},
			{
				Jar:       "net.minecraftforge:binarypatcher:1.1.1",
				Classpath: []string{"net.minecraftforge:installertools:1.3.2"},
				Args:      []string{"--output", "[com.example:patched:1.0]", "--data", "{MOJMAPS}"},
				Outputs:   map[string]string{"com.example:patched:1.0": sha1Hex(outContent)},
			},
		},
	}
	var events []Event
	res, err := Run(context.Background(), Options{
		JavaPath:     "java",
		LibrariesDir: libs,
		Profile:      profile,
		Side:         "client",
		Emit:         func(ev Event) { events = append(events, ev) },
	})
	if err != nil {
		t.Fatalf("Run: %v", err)
	}
	if res.Ran != 1 || res.Skipped != 1 || res.Verified != 1 {
		t.Fatalf("result = %+v", res)
	}
	if len(calls) != 1 {
		t.Fatalf("expected 1 java invocation, got %d", len(calls))
	}
	argv := calls[0]
	if argv[0] != "java" || argv[1] != "-cp" || argv[3] != "net.minecraftforge.binarypatcher.ConsoleTool" {
		t.Fatalf("argv = %v", argv)
	}
	if !strings.Contains(argv[2], "binarypatcher-1.1.1.jar") || !strings.Contains(argv[2], "installertools-1.3.2.jar") {
		t.Errorf("classpath = %q", argv[2])
	}
	wantArgs := []string{"--output", outputPath, "--data", filepath.Join(libs, "net", "minecraft", "client", "1.20.1", "client-1.20.1-mappings.txt")}
	if strings.Join(argv[4:], "|") != strings.Join(wantArgs, "|") {
		t.Errorf("processor args = %v, want %v", argv[4:], wantArgs)
	}
	if len(events) < 3 || events[0].Type != "processor_start" || events[len(events)-1].Type != "processor_done" {
		t.Errorf("events = %+v", events)
	}
	if len(res.Log) == 0 || res.Log[0] != "fake processor output" {
		t.Errorf("log = %v", res.Log)
	}
}

func TestRunProcessorFailureAndBadOutput(t *testing.T) {
	libs := filepath.Join(t.TempDir(), "libraries")
	jarPath := filepath.Join(libs, "net", "example", "proc", "1.0", "proc-1.0.jar")
	if err := os.MkdirAll(filepath.Dir(jarPath), 0o755); err != nil {
		t.Fatal(err)
	}
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	w, _ := zw.Create("META-INF/MANIFEST.MF")
	_, _ = w.Write([]byte("Main-Class: x.Main\n"))
	_ = zw.Close()
	if err := os.WriteFile(jarPath, buf.Bytes(), 0o644); err != nil {
		t.Fatal(err)
	}
	orig := runCommand
	defer func() { runCommand = orig }()

	profile := &Profile{Processors: []Processor{{Jar: "net.example:proc:1.0"}}}
	runCommand = func(ctx context.Context, dir, name string, args []string, onLine func(string)) (int, error) {
		return 1, errors.New("boom")
	}
	if _, err := Run(context.Background(), Options{JavaPath: "java", LibrariesDir: libs, Profile: profile}); err == nil || !strings.Contains(err.Error(), "failed") {
		t.Errorf("expected processor failure, got %v", err)
	}

	// Output declared with a literal SHA1 that does not match the produced file.
	runCommand = func(ctx context.Context, dir, name string, args []string, onLine func(string)) (int, error) {
		return 0, nil
	}
	bad := &Profile{Processors: []Processor{{
		Jar:     "net.example:proc:1.0",
		Outputs: map[string]string{"net.example:out:1.0": strings.Repeat("0", 40)},
	}}}
	if _, err := Run(context.Background(), Options{JavaPath: "java", LibrariesDir: libs, Profile: bad}); err == nil || !strings.Contains(err.Error(), "missing") {
		t.Errorf("expected missing output error, got %v", err)
	}
}

func TestExtractJarEntryMissing(t *testing.T) {
	jar := makeJar(t, map[string]string{"a": "b"})
	if _, err := ExtractJarEntry(jar, "/data/none.bin", t.TempDir()); err == nil {
		t.Error("expected error for missing entry")
	}
}
