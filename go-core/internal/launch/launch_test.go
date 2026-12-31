package launch

import (
	"path/filepath"
	"strings"
	"testing"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

func TestAutoMemory(t *testing.T) {
	cases := []struct {
		ramMB   int
		wantXms int
		wantXmx int
	}{
		{0, 512, 1024},
		{2048, 256, 512},
		{4096, 704, 1408},
		{8192, 1792, 3648},
		{12288, 2048, 4096},
		{16384, 2048, 4096},
	}
	for _, tc := range cases {
		xms, xmx, reason := AutoMemory(tc.ramMB)
		if xms != tc.wantXms || xmx != tc.wantXmx {
			t.Errorf("AutoMemory(%d) = (%d, %d), want (%d, %d) [%s]", tc.ramMB, xms, xmx, tc.wantXms, tc.wantXmx, reason)
		}
		if reason == "" {
			t.Errorf("AutoMemory(%d): empty reason", tc.ramMB)
		}
		if xms > xmx || xmx%64 != 0 {
			t.Errorf("AutoMemory(%d): invalid plan xms=%d xmx=%d", tc.ramMB, xms, xmx)
		}
	}
}

func TestPlanMemory(t *testing.T) {
	plan, err := PlanMemory(MemoryConfig{})
	if err != nil || plan.Mode != "auto" || plan.XmxMB == 0 {
		t.Fatalf("auto default = %+v, %v", plan, err)
	}
	plan, err = PlanMemory(MemoryConfig{Mode: "manual", MaxMB: 2048})
	if err != nil {
		t.Fatal(err)
	}
	if plan.XmsMB != 1024 || plan.XmxMB != 2048 || plan.Mode != "manual" {
		t.Errorf("manual plan = %+v", plan)
	}
	if _, err := PlanMemory(MemoryConfig{Mode: "manual", MinMB: 4096, MaxMB: 2048}); err == nil {
		t.Error("expected error when min > max")
	}
	if _, err := PlanMemory(MemoryConfig{Mode: "manual"}); err == nil {
		t.Error("expected error when max is missing")
	}
	if _, err := PlanMemory(MemoryConfig{Mode: "turbo"}); err == nil {
		t.Error("expected error for unknown mode")
	}
}

func TestGCArgs(t *testing.T) {
	balanced := strings.Join(GCArgs(GCBalanced), " ")
	if !strings.Contains(balanced, "-XX:+UseG1GC") || !strings.Contains(balanced, "G1HeapRegionSize=8M") {
		t.Errorf("balanced = %s", balanced)
	}
	if strings.Contains(balanced, "AlwaysPreTouch") {
		t.Errorf("balanced must not pre-touch the heap on mobile: %s", balanced)
	}
	aggressive := strings.Join(GCArgs("aggressive"), " ")
	if !strings.Contains(aggressive, "-XX:+AlwaysPreTouch") || !strings.Contains(aggressive, "G1HeapRegionSize=16M") {
		t.Errorf("aggressive = %s", aggressive)
	}
	low := strings.Join(GCArgs("low_latency"), " ")
	if !strings.Contains(low, "MaxGCPauseMillis=50") {
		t.Errorf("low latency = %s", low)
	}
	if got := GCArgs("nonsense"); strings.Join(got, " ") != balanced {
		t.Errorf("unknown profile must fall back to balanced")
	}
	if got := GCArgs(GCMinimal); len(got) != 4 {
		t.Errorf("minimal = %v", got)
	}
}

func testResolved() *manifest.Resolved {
	return &manifest.Resolved{
		ID:         "1.21.4",
		Type:       "release",
		MainClass:  "net.minecraft.client.main.Main",
		Assets:     "19",
		AssetIndex: &manifest.AssetIndex{ID: "19"},
		Libraries: []manifest.Library{
			{
				Name: "com.example:lib:1.0",
				Downloads: &manifest.LibraryDownloads{Artifact: &manifest.Artifact{
					Path: "com/example/lib/1.0/lib-1.0.jar",
					URL:  "https://libraries.minecraft.net/com/example/lib/1.0/lib-1.0.jar",
				}},
			},
			{
				Name:  "osx-only:lib:1.0",
				Rules: []manifest.Rule{{Action: "allow", OS: &manifest.OSRule{Name: "osx"}}},
				Downloads: &manifest.LibraryDownloads{Artifact: &manifest.Artifact{
					Path: "osx/only/lib/1.0/lib-1.0.jar",
					URL:  "https://libraries.minecraft.net/osx/only/lib/1.0/lib-1.0.jar",
				}},
			},
			{
				Name: "org.lwjgl:lwjgl:3.3.3",
				Downloads: &manifest.LibraryDownloads{
					Artifact: &manifest.Artifact{Path: "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"},
					Classifiers: map[string]manifest.Artifact{
						"natives-linux": {Path: "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar"},
					},
				},
				Natives: map[string]string{"linux": "natives-linux"},
			},
		},
		JVMArgs: []manifest.Arg{
			{Values: []string{"-Djava.library.path=${natives_directory}"}},
			{Values: []string{"-Dminecraft.launcher.brand=${launcher_name}"}},
			{Values: []string{"-cp", "${classpath}"}},
		},
		GameArgs: []manifest.Arg{
			{Values: []string{
				"--username", "${auth_player_name}",
				"--version", "${version_name}",
				"--uuid", "${auth_uuid}",
				"--accessToken", "${auth_access_token}",
				"--userType", "${user_type}",
				"--assetIndex", "${assets_index_name}",
			}},
			{
				Rules:  []manifest.Rule{{Action: "allow", Features: map[string]bool{"has_custom_resolution": true}}},
				Values: []string{"--width", "${resolution_width}", "--height", "${resolution_height}"},
			},
		},
	}
}

func TestBuildCommand(t *testing.T) {
	root := filepath.Join(t.TempDir(), "minecraft")
	libs := filepath.Join(root, "libraries")
	natives := filepath.Join(root, "versions", "1.21.4", "natives-arm64")
	clientJar := filepath.Join(root, "versions", "1.21.4", "1.21.4.jar")

	cmd, err := Build(Options{
		Version:         testResolved(),
		GameDir:         filepath.Join(root, "versions", "1.21.4"),
		AssetsDir:       filepath.Join(root, "assets"),
		LibrariesDir:    libs,
		NativesDir:      natives,
		ClientJar:       clientJar,
		JavaPath:        "/data/java/bin/java",
		Account:         Account{Username: "Steve", UUID: "12345678-1234-1234-1234-1234567890AB", AccessToken: "tok-SECRET"},
		Memory:          MemoryConfig{Mode: "manual", MinMB: 1024, MaxMB: 2048},
		GCProfile:       GCBalanced,
		Width:           1280,
		Height:          720,
		LauncherName:    "Astra",
		LauncherVersion: "1.7.6",
		OS:              "linux",
		Arch:            "arm64",
	})
	if err != nil {
		t.Fatal(err)
	}

	joined := strings.Join(cmd.Args, "\n")
	if cmd.Args[0] != "-Xms1024M" || cmd.Args[1] != "-Xmx2048M" {
		t.Errorf("heap flags = %v", cmd.Args[:2])
	}
	if cmd.Memory.XmsMB != 1024 || cmd.Memory.XmxMB != 2048 {
		t.Errorf("memory plan = %+v", cmd.Memory)
	}
	if !strings.Contains(joined, "-XX:+UseG1GC") {
		t.Error("G1GC flags missing")
	}
	if strings.Count(joined, "-Djava.library.path=") != 1 {
		t.Errorf("java.library.path must be emitted exactly once:\n%s", joined)
	}
	if !strings.Contains(joined, "-Djava.library.path="+natives) {
		t.Error("java.library.path does not point at the natives dir")
	}
	if strings.Count(joined, "\n-cp\n") != 1 {
		t.Errorf("classpath flag must be emitted exactly once:\n%s", joined)
	}
	if !strings.Contains(joined, "-Dminecraft.launcher.brand=Astra") {
		t.Error("launcher brand placeholder not expanded")
	}

	wantCP := strings.Join([]string{
		filepath.Join(libs, "com", "example", "lib", "1.0", "lib-1.0.jar"),
		filepath.Join(libs, "org", "lwjgl", "lwjgl", "3.3.3", "lwjgl-3.3.3.jar"),
		clientJar,
	}, ":")
	if got := strings.Join(cmd.Classpath, ":"); got != wantCP {
		t.Errorf("classpath = %s\nwant %s", got, wantCP)
	}
	if strings.Contains(joined, "osx") {
		t.Errorf("osx-only library leaked into the linux launch:\n%s", joined)
	}

	mainIdx := -1
	for i, a := range cmd.Args {
		if a == "net.minecraft.client.main.Main" {
			mainIdx = i
			break
		}
	}
	if mainIdx < 0 || mainIdx+1 >= len(cmd.Args) || cmd.Args[mainIdx+1] != "--username" {
		t.Errorf("main class position wrong: idx=%d", mainIdx)
	}
	expectedPairs := [][2]string{
		{"--username", "Steve"},
		{"--version", "1.21.4"},
		{"--uuid", "123456781234123412341234567890ab"},
		{"--accessToken", "tok-SECRET"},
		{"--userType", "msa"},
		{"--assetIndex", "19"},
		{"--width", "1280"},
		{"--height", "720"},
	}
	for _, pair := range expectedPairs {
		if !containsSequence(cmd.Args, pair[0], pair[1]) {
			t.Errorf("missing game args %s %s in:\n%s", pair[0], pair[1], joined)
		}
	}

	redacted := strings.Join(cmd.RedactedArgs, "\n")
	if strings.Contains(redacted, "tok-SECRET") {
		t.Error("access token leaked into RedactedArgs")
	}
	if !strings.Contains(redacted, "--accessToken\n***") {
		t.Errorf("token was not masked:\n%s", redacted)
	}
	if len(cmd.RedactedArgs) != len(cmd.Args) {
		t.Error("RedactedArgs must have the same length as Args")
	}
	if cmd.WorkDir != filepath.Join(root, "versions", "1.21.4") {
		t.Errorf("WorkDir = %q", cmd.WorkDir)
	}
	if argv := cmd.Argv(); argv[0] != "/data/java/bin/java" || len(argv) != len(cmd.Args)+1 {
		t.Errorf("Argv = %v", argv[:2])
	}
}

func TestBuildCommandWithoutCustomResolution(t *testing.T) {
	root := t.TempDir()
	cmd, err := Build(Options{
		Version:      testResolved(),
		GameDir:      root,
		AssetsDir:    filepath.Join(root, "assets"),
		LibrariesDir: filepath.Join(root, "libraries"),
		NativesDir:   filepath.Join(root, "natives"),
		ClientJar:    filepath.Join(root, "client.jar"),
		JavaPath:     "java",
		Account:      Account{Username: "Alex"},
		Memory:       MemoryConfig{Mode: "manual", MaxMB: 1024},
	})
	if err != nil {
		t.Fatal(err)
	}
	joined := strings.Join(cmd.Args, "\n")
	if strings.Contains(joined, "--width") {
		t.Errorf("resolution args must be omitted when no resolution is requested:\n%s", joined)
	}
	if !strings.Contains(joined, "-Djava.library.path="+filepath.Join(root, "natives")) {
		t.Error("java.library.path fallback missing")
	}
}

func TestBuildCommandLegacyArguments(t *testing.T) {
	v := &manifest.Resolved{
		ID:         "1.8.9",
		Type:       "release",
		MainClass:  "net.minecraft.client.main.Main",
		Assets:     "1.8",
		LegacyArgs: "--username ${auth_player_name} --gameDir ${game_directory} --assetsDir ${assets_root}",
	}
	root := t.TempDir()
	cmd, err := Build(Options{
		Version:      v,
		GameDir:      filepath.Join(root, "game"),
		AssetsDir:    filepath.Join(root, "assets"),
		LibrariesDir: filepath.Join(root, "libraries"),
		NativesDir:   filepath.Join(root, "natives"),
		ClientJar:    filepath.Join(root, "client.jar"),
		JavaPath:     "java",
		Account:      Account{Username: "Steve", UserType: "legacy"},
		Memory:       MemoryConfig{Mode: "manual", MaxMB: 1024},
		Width:        854,
		Height:       480,
		Demo:         true,
	})
	if err != nil {
		t.Fatal(err)
	}
	joined := strings.Join(cmd.Args, "\n")
	for _, want := range []string{"--username\nSteve", "--gameDir\n" + filepath.Join(root, "game"), "--width\n854", "--height\n480", "--demo"} {
		if !strings.Contains(joined, want) {
			t.Errorf("missing %q in legacy args:\n%s", want, joined)
		}
	}
	if strings.Count(joined, "--width") != 1 || strings.Count(joined, "--demo") != 1 {
		t.Errorf("legacy args duplicated:\n%s", joined)
	}
}

func TestBuildCommandValidation(t *testing.T) {
	base := Options{
		Version:      testResolved(),
		GameDir:      "g",
		LibrariesDir: "l",
		NativesDir:   "n",
		ClientJar:    "c.jar",
		JavaPath:     "java",
		Account:      Account{Username: "Steve"},
	}
	cases := []struct {
		name   string
		mutate func(*Options)
	}{
		{"nil version", func(o *Options) { o.Version = nil }},
		{"no java", func(o *Options) { o.JavaPath = "" }},
		{"no username", func(o *Options) { o.Account.Username = "" }},
		{"no natives dir", func(o *Options) { o.NativesDir = "" }},
		{"no client jar", func(o *Options) { o.ClientJar = "" }},
	}
	for _, tc := range cases {
		o := base
		tc.mutate(&o)
		if _, err := Build(o); err == nil {
			t.Errorf("%s: expected error", tc.name)
		}
	}
}

func TestExpand(t *testing.T) {
	vars := map[string]string{"a": "1"}
	if got := ExpandMap("x${a}y${unknown}z", vars); got != "x1y${unknown}z" {
		t.Errorf("ExpandMap = %q", got)
	}
	if got := ExpandMap("no placeholders", vars); got != "no placeholders" {
		t.Errorf("ExpandMap = %q", got)
	}
	if got := ExpandMap("${a", vars); got != "${a" {
		t.Errorf("unterminated placeholder = %q", got)
	}
}

func containsSequence(args []string, first, second string) bool {
	for i := 0; i+1 < len(args); i++ {
		if args[i] == first && args[i+1] == second {
			return true
		}
	}
	return false
}

func TestBuildCommandLoggingArgument(t *testing.T) {
	v := &manifest.Resolved{
		ID:        "1.21.4",
		Type:      "release",
		MainClass: "net.minecraft.client.main.Main",
		Assets:    "19",
		Logging: &manifest.Logging{Client: &manifest.LoggingClient{
			Argument: "-Dlog4j.configurationFile=${path}",
			File:     manifest.LogFile{ID: "client-1.12.xml"},
		}},
	}
	root := t.TempDir()
	cmd, err := Build(Options{
		Version:      v,
		GameDir:      root,
		AssetsDir:    filepath.Join(root, "assets"),
		LibrariesDir: filepath.Join(root, "libraries"),
		NativesDir:   filepath.Join(root, "natives"),
		ClientJar:    filepath.Join(root, "client.jar"),
		JavaPath:     "java",
		Account:      Account{Username: "Steve"},
		Memory:       MemoryConfig{Mode: "manual", MaxMB: 1024},
	})
	if err != nil {
		t.Fatal(err)
	}
	want := "-Dlog4j.configurationFile=" + filepath.Join(root, "assets", "log_configs", "client-1.12.xml")
	if !containsArg(cmd.Args, want) {
		t.Errorf("logging argument %q missing in %v", want, cmd.Args)
	}
	// The logging argument must come before the classpath flag.
	cpIdx, logIdx := -1, -1
	for i, a := range cmd.Args {
		if a == "-cp" && cpIdx < 0 {
			cpIdx = i
		}
		if a == want {
			logIdx = i
		}
	}
	if logIdx < 0 || cpIdx < 0 || logIdx > cpIdx {
		t.Errorf("logging arg index %d, classpath index %d", logIdx, cpIdx)
	}
}

func TestBuildCommandLegacyGameAssets(t *testing.T) {
	v := &manifest.Resolved{
		ID:         "1.6.4",
		Type:       "release",
		MainClass:  "net.minecraft.client.main.Main",
		Assets:     "legacy",
		LegacyArgs: "--username ${auth_player_name} --assetsDir ${game_assets} --assetIndex ${assets_index_name}",
	}
	root := t.TempDir()
	assets := filepath.Join(root, "assets")
	cmd, err := Build(Options{
		Version:         v,
		GameDir:         filepath.Join(root, "game"),
		AssetsDir:       assets,
		LegacyAssetsDir: filepath.Join(assets, "virtual"),
		LibrariesDir:    filepath.Join(root, "libraries"),
		NativesDir:      filepath.Join(root, "natives"),
		ClientJar:       filepath.Join(root, "client.jar"),
		JavaPath:        "java",
		Account:         Account{Username: "Steve", UserType: "legacy"},
		Memory:          MemoryConfig{Mode: "manual", MaxMB: 1024},
	})
	if err != nil {
		t.Fatal(err)
	}
	joined := strings.Join(cmd.Args, "\n")
	if !strings.Contains(joined, "--assetsDir\n"+filepath.Join(assets, "virtual")) {
		t.Errorf("game_assets was not redirected to the virtual dir:\n%s", joined)
	}
	if !strings.Contains(joined, "--assetIndex\nlegacy") {
		t.Errorf("assets_index_name wrong:\n%s", joined)
	}
}
