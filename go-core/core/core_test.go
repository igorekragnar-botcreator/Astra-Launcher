package core

import (
	"archive/zip"
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/download"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/launch"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

func planFixture() *manifest.Resolved {
	return &manifest.Resolved{
		ID:         "1.21.4",
		Type:       "release",
		MainClass:  "net.minecraft.client.main.Main",
		Assets:     "19",
		AssetIndex: &manifest.AssetIndex{ID: "19", SHA1: "idx", Size: 100, URL: "https://piston-meta.mojang.com/v1/packages/idx/19.json"},
		Client:     &manifest.Download{SHA1: "cc", Size: 1000, URL: "https://piston-data.mojang.com/v1/objects/cc/client.jar"},
		JarID:      "1.21.4",
		Libraries: []manifest.Library{
			{
				Name: "com.example:lib:1.0",
				Downloads: &manifest.LibraryDownloads{Artifact: &manifest.Artifact{
					Path: "com/example/lib/1.0/lib-1.0.jar", SHA1: "l1", Size: 10,
					URL: "https://libraries.minecraft.net/com/example/lib/1.0/lib-1.0.jar",
				}},
			},
			{
				Name:  "windows-only:lib:1.0",
				Rules: []manifest.Rule{{Action: "allow", OS: &manifest.OSRule{Name: "windows"}}},
				Downloads: &manifest.LibraryDownloads{Artifact: &manifest.Artifact{
					Path: "windows/only/lib-1.0.jar", URL: "https://libraries.minecraft.net/windows/only/lib-1.0.jar",
				}},
			},
			{
				Name: "org.lwjgl:lwjgl:3.3.3",
				Downloads: &manifest.LibraryDownloads{
					Artifact: &manifest.Artifact{
						Path: "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar", SHA1: "l2", Size: 20,
						URL: "https://libraries.minecraft.net/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar",
					},
					Classifiers: map[string]manifest.Artifact{
						"natives-linux": {
							Path: "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar", SHA1: "n1", Size: 5,
							URL: "https://libraries.minecraft.net/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar",
						},
					},
				},
				Natives: map[string]string{"linux": "natives-linux"},
				Extract: &manifest.Extract{Exclude: []string{"META-INF/"}},
			},
		},
		JVMArgs: []manifest.Arg{
			{Values: []string{"-Djava.library.path=${natives_directory}"}},
			{Values: []string{"-cp", "${classpath}"}},
		},
		GameArgs: []manifest.Arg{
			{Values: []string{"--username", "${auth_player_name}", "--version", "${version_name}"}},
		},
		Logging: &manifest.Logging{Client: &manifest.LoggingClient{
			Argument: "-Dlog4j.configurationFile=${path}",
			File:     manifest.LogFile{ID: "client-1.12.xml", SHA1: "lg", Size: 50, URL: "https://piston-data.mojang.com/v1/objects/lg/client-1.12.xml"},
		}},
	}
}

const assetIndexFixture = `{"objects":{
	"minecraft/sounds/a.ogg":{"hash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","size":10},
	"icons/icon.png":{"hash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","size":20}
}}`

func TestPlanFor(t *testing.T) {
	dirs := NewDirs(t.TempDir())
	plan, err := PlanFor(planFixture(), dirs, assetIndexFixture, PlanOptions{Mirror: true})
	if err != nil {
		t.Fatal(err)
	}
	var paths []string
	for _, task := range plan.Tasks {
		paths = append(paths, task.Path)
	}
	want := []string{
		"versions/1.21.4/1.21.4.jar",
		"libraries/com/example/lib/1.0/lib-1.0.jar",
		"libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar",
		"libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar",
		"assets/indexes/19.json",
		"assets/log_configs/client-1.12.xml",
	}
	if len(paths) != len(want)+2 {
		t.Fatalf("tasks = %v", paths)
	}
	for i, w := range want {
		if paths[i] != w {
			t.Errorf("task[%d] = %q, want %q", i, paths[i], w)
		}
	}
	// The two asset objects come last, order depends on map iteration.
	assets := map[string]bool{paths[len(want)]: true, paths[len(want)+1]: true}
	if !assets["assets/objects/aa/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"] || !assets["assets/objects/bb/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"] {
		t.Errorf("asset tasks = %v", paths[len(want):])
	}
	for _, task := range plan.Tasks {
		if strings.Contains(task.Path, "windows") {
			t.Errorf("windows-only library leaked: %s", task.Path)
		}
		if strings.Contains(task.Path, "\\") {
			t.Errorf("task path must use forward slashes: %s", task.Path)
		}
	}
	if len(plan.Natives) != 1 || plan.Natives[0].Path != "libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar" {
		t.Fatalf("natives = %+v", plan.Natives)
	}
	if len(plan.Natives[0].Exclude) != 1 || plan.Natives[0].Exclude[0] != "META-INF/" {
		t.Errorf("natives exclude = %v", plan.Natives[0].Exclude)
	}
	// Mirror: library task gets a second BMCLAPI URL, official URL stays first.
	for _, task := range plan.Tasks {
		if strings.HasSuffix(task.Path, "lib-1.0.jar") {
			if len(task.URLs) != 2 || !strings.HasPrefix(task.URLs[0], "https://libraries.minecraft.net/") {
				t.Errorf("library urls = %v", task.URLs)
			}
			if task.URLs[1] != "https://bmclapi2.bangbang93.com/maven/com/example/lib/1.0/lib-1.0.jar" {
				t.Errorf("mirror url = %q", task.URLs[1])
			}
		}
		if strings.HasSuffix(task.Path, ".ogg") || strings.Contains(task.Path, "/objects/") {
			if len(task.URLs) != 2 || task.URLs[1] != "https://bmclapi2.bangbang93.com/assets/"+task.SHA1[:2]+"/"+task.SHA1 {
				t.Errorf("asset urls = %v", task.URLs)
			}
		}
	}
	wantBytes := int64(1000 + 10 + 20 + 5 + 100 + 50 + 10 + 20)
	if plan.TotalBytes != wantBytes {
		t.Errorf("TotalBytes = %d, want %d", plan.TotalBytes, wantBytes)
	}

	// Without asset index: only the index json task, no object tasks.
	plan2, err := PlanFor(planFixture(), dirs, "", PlanOptions{})
	if err != nil {
		t.Fatal(err)
	}
	if len(plan2.Tasks) != 6 {
		t.Errorf("tasks without asset index = %d, want 6", len(plan2.Tasks))
	}
	for _, task := range plan2.Tasks {
		if len(task.URLs) != 1 {
			t.Errorf("mirror disabled but %s has %d urls", task.Path, len(task.URLs))
		}
	}
}

func TestPlanForErrors(t *testing.T) {
	if _, err := PlanFor(nil, NewDirs(t.TempDir()), "", PlanOptions{}); err == nil {
		t.Error("expected error for nil version")
	}
	v := planFixture()
	v.Client = nil
	if _, err := PlanFor(v, NewDirs(t.TempDir()), "", PlanOptions{}); err == nil {
		t.Error("expected error for version without client download")
	}
	if _, err := PlanAssets("{not json", false); err == nil {
		t.Error("expected error for broken asset index")
	}
}

func TestMirrorURL(t *testing.T) {
	cases := map[string]string{
		"https://libraries.minecraft.net/com/example/lib.jar":                "https://bmclapi2.bangbang93.com/maven/com/example/lib.jar",
		"https://resources.download.minecraft.net/ab/abcdef":                 "https://bmclapi2.bangbang93.com/assets/ab/abcdef",
		"https://piston-meta.mojang.com/v1/packages/idx/19.json":             "https://bmclapi2.bangbang93.com/v1/packages/idx/19.json",
		"https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.9/x.jar": "https://bmclapi2.bangbang93.com/maven/net/fabricmc/fabric-loader/0.16.9/x.jar",
	}
	for in, want := range cases {
		got, ok := MirrorURL(in)
		if !ok || got != want {
			t.Errorf("MirrorURL(%q) = (%q, %v), want %q", in, got, ok, want)
		}
	}
	for _, in := range []string{"https://piston-data.mojang.com/v1/objects/cc/client.jar", "https://example.com/x.jar", "not a url"} {
		if got, ok := MirrorURL(in); ok {
			t.Errorf("MirrorURL(%q) = %q, want no mirror", in, got)
		}
	}
}

func TestResolveRequiresParentForInheritsFrom(t *testing.T) {
	child := `{"id":"fabric-loader-0.16.9-1.21.4","inheritsFrom":"1.21.4","mainClass":"net.fabricmc.KnotClient"}`
	if _, err := Resolve(child, ""); err == nil {
		t.Fatal("expected error when parent json is missing")
	}
	parent := `{"id":"1.21.4","type":"release","mainClass":"net.minecraft.client.main.Main","downloads":{"client":{"url":"https://example.invalid/c.jar","sha1":"cc","size":1}}}`
	res, err := Resolve(child, parent)
	if err != nil {
		t.Fatal(err)
	}
	if res.MainClass != "net.fabricmc.KnotClient" || res.JarID != "1.21.4" || res.Client == nil {
		t.Errorf("resolved = %+v", res)
	}
	if _, err := Resolve("{broken", ""); err == nil {
		t.Error("expected error for broken json")
	}
}

func TestBuildLaunchFromJSON(t *testing.T) {
	resolved := planFixture()
	resolved.Libraries = resolved.Libraries[:1] // keep the test command small
	raw, err := json.Marshal(resolved)
	if err != nil {
		t.Fatal(err)
	}
	root := t.TempDir()
	reqJSON, err := json.Marshal(LaunchRequest{
		Resolved:        raw,
		Root:            root,
		JavaPath:        "/data/user/0/dev.astra.launcher/files/runtimes/java-runtime-delta/bin/java",
		Account:         launch.Account{Username: "Steve", UUID: "12345678-1234-1234-1234-1234567890ab", AccessToken: "secret-token", UserType: "msa"},
		Memory:          launch.MemoryConfig{Mode: "auto", DeviceRAMMB: 8192},
		GCProfile:       "balanced",
		LauncherName:    "Astra",
		LauncherVersion: "1.7.6",
		OS:              "linux",
		Arch:            "arm64",
	})
	if err != nil {
		t.Fatal(err)
	}
	var req LaunchRequest
	if err := json.Unmarshal(reqJSON, &req); err != nil {
		t.Fatal(err)
	}
	cmd, err := BuildLaunch(req)
	if err != nil {
		t.Fatal(err)
	}
	if cmd.Memory.XmsMB != 1792 || cmd.Memory.XmxMB != 3648 || cmd.Memory.Mode != "auto" {
		t.Errorf("memory = %+v", cmd.Memory)
	}
	joined := strings.Join(cmd.Args, "\n")
	if !strings.Contains(joined, "-Xmx3648M") || !strings.Contains(joined, "-XX:+UseG1GC") {
		t.Errorf("args = %s", joined)
	}
	if !strings.Contains(joined, "net.minecraft.client.main.Main") {
		t.Errorf("main class missing: %s", joined)
	}
	if strings.Contains(strings.Join(cmd.RedactedArgs, "\n"), "secret-token") {
		t.Error("token leaked into RedactedArgs")
	}
	clientJar := filepath.Join(root, "versions", "1.21.4", "1.21.4.jar")
	if cmd.Classpath[len(cmd.Classpath)-1] != clientJar {
		t.Errorf("client jar = %q, want %q", cmd.Classpath[len(cmd.Classpath)-1], clientJar)
	}
	nativesDir := filepath.Join(root, "versions", "1.21.4", "natives-arm64")
	if !strings.Contains(joined, "-Djava.library.path="+nativesDir) {
		t.Errorf("default natives dir not used: %s", joined)
	}
}

func makeZip(t *testing.T, files map[string]string) []byte {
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
	return buf.Bytes()
}

func TestDownloadExtractsNatives(t *testing.T) {
	nativesZip := makeZip(t, map[string]string{
		"liblwjgl.so":          "elf",
		"META-INF/MANIFEST.MF": "Manifest-Version: 1.0",
		"sub/libopenal.so":     "elf2",
		"../escape.so":         "bad",
	})
	payloads := map[string][]byte{
		"/client.jar":  []byte("client"),
		"/natives.jar": nativesZip,
	}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		p, ok := payloads[r.URL.Path]
		if !ok {
			http.NotFound(w, r)
			return
		}
		_, _ = w.Write(p)
	}))
	defer srv.Close()

	root := t.TempDir()
	dirs := NewDirs(root)
	nativesDir := dirs.NativesDir("1.21.4", "arm64")
	req := DownloadRequest{
		Dir: root,
		Tasks: []download.Task{
			{Path: "versions/1.21.4/1.21.4.jar", URLs: []string{srv.URL + "/client.jar"}, Size: 6},
			{Path: "libraries/natives.jar", URLs: []string{srv.URL + "/natives.jar"}, Size: int64(len(nativesZip))},
		},
		Natives:    []NativesJar{{Path: "libraries/natives.jar", Exclude: []string{"META-INF/"}}},
		NativesDir: nativesDir,
		Workers:    4,
	}
	res, err := Download(context.Background(), req, nil)
	if err != nil {
		t.Fatal(err)
	}
	if res.Downloaded != 2 || res.Failed != 0 || len(res.Errors) != 0 {
		t.Fatalf("result = %+v", res)
	}
	if data, err := os.ReadFile(filepath.Join(root, "versions", "1.21.4", "1.21.4.jar")); err != nil || string(data) != "client" {
		t.Errorf("client jar = %q, err=%v", data, err)
	}
	if data, err := os.ReadFile(filepath.Join(nativesDir, "liblwjgl.so")); err != nil || string(data) != "elf" {
		t.Errorf("liblwjgl.so = %q, err=%v", data, err)
	}
	if _, err := os.Stat(filepath.Join(nativesDir, "sub", "libopenal.so")); err != nil {
		t.Errorf("sub/libopenal.so missing: %v", err)
	}
	if _, err := os.Stat(filepath.Join(nativesDir, "META-INF")); !os.IsNotExist(err) {
		t.Error("META-INF must be excluded from natives extraction")
	}
	if _, err := os.Stat(filepath.Join(filepath.Dir(nativesDir), "escape.so")); !os.IsNotExist(err) {
		t.Error("zip slip entry escaped the natives dir")
	}
}

func TestExtractNativesRejectsBadInput(t *testing.T) {
	if err := ExtractNatives(filepath.Join(t.TempDir(), "missing.jar"), t.TempDir(), nil); err == nil {
		t.Error("expected error for missing jar")
	}
	jar := filepath.Join(t.TempDir(), "n.jar")
	if err := os.WriteFile(jar, makeZip(t, map[string]string{"a.so": "x"}), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := ExtractNatives(jar, "", nil); err == nil {
		t.Error("expected error for empty destination")
	}
}

func TestLegacyAssets(t *testing.T) {
	index := `{"objects":{
		"sound/a.ogg":{"hash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","size":5},
		"lang/ru.lang":{"hash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","size":3}
	},"virtual":true}`
	layout, err := ParseLegacyAssetLayout(index)
	if err != nil {
		t.Fatal(err)
	}
	if !layout.Virtual || layout.MapToResources {
		t.Errorf("layout = %+v", layout)
	}
	root := t.TempDir()
	assets := filepath.Join(root, "assets")
	gameDir := filepath.Join(root, "game")
	for rel, content := range map[string]string{
		"objects/aa/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa": "audio",
		"objects/bb/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb": "ru!",
	} {
		p := filepath.Join(assets, filepath.FromSlash(rel))
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte(content), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	n, err := MaterializeLegacyAssets(index, assets, gameDir)
	if err != nil || n != 2 {
		t.Fatalf("MaterializeLegacyAssets = (%d, %v), want 2", n, err)
	}
	data, err := os.ReadFile(filepath.Join(assets, "virtual", "sound", "a.ogg"))
	if err != nil || string(data) != "audio" {
		t.Errorf("virtual/sound/a.ogg = %q, err=%v", data, err)
	}
	if data, err := os.ReadFile(filepath.Join(assets, "virtual", "lang", "ru.lang")); err != nil || string(data) != "ru!" {
		t.Errorf("virtual/lang/ru.lang = %q, err=%v", data, err)
	}
	// Second run: everything already materialized.
	if n, err := MaterializeLegacyAssets(index, assets, gameDir); err != nil || n != 0 {
		t.Errorf("second run = (%d, %v), want 0", n, err)
	}

	// map_to_resources puts the files into <gameDir>/resources.
	mapIndex := `{"objects":{"pack.mcmeta":{"hash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","size":5}},"map_to_resources":true}`
	if n, err := MaterializeLegacyAssets(mapIndex, assets, gameDir); err != nil || n != 1 {
		t.Fatalf("map_to_resources = (%d, %v)", n, err)
	}
	if data, err := os.ReadFile(filepath.Join(gameDir, "resources", "pack.mcmeta")); err != nil || string(data) != "audio" {
		t.Errorf("resources/pack.mcmeta = %q, err=%v", data, err)
	}

	// Modern indexes are a no-op; broken json is an error.
	if n, err := MaterializeLegacyAssets(`{"objects":{}}`, assets, gameDir); err != nil || n != 0 {
		t.Errorf("modern index = (%d, %v)", n, err)
	}
	if _, err := MaterializeLegacyAssets("{broken", assets, gameDir); err == nil {
		t.Error("expected error for broken index")
	}
}

func TestRunProcessorsReadsInstallerJar(t *testing.T) {
	// A profile with no client processors: validates the jar reading path end to end.
	jar := filepath.Join(t.TempDir(), "installer.jar")
	if err := os.WriteFile(jar, makeZip(t, map[string]string{
		"install_profile.json": `{"spec":1,"minecraft":"1.20.1","processors":[{"sides":["server"],"jar":"net.minecraftforge:installertools:1.3.2","args":[]}]}`,
	}), 0o644); err != nil {
		t.Fatal(err)
	}
	res, err := RunProcessors(context.Background(), ProcessorRequest{
		JavaPath:     "java",
		InstallerJar: jar,
		LibrariesDir: t.TempDir(),
		Side:         "client",
	}, nil)
	if err != nil {
		t.Fatal(err)
	}
	if res.Ran != 0 || res.Skipped != 1 {
		t.Errorf("result = %+v", res)
	}
	if _, err := RunProcessors(context.Background(), ProcessorRequest{JavaPath: "java", LibrariesDir: t.TempDir()}, nil); err == nil {
		t.Error("expected error when neither installerJar nor profileJson is given")
	}
}
