package manifest

import (
	"encoding/json"
	"testing"
)

func TestEvaluateRules(t *testing.T) {
	env := Env{
		OS:       "android", // must behave like linux
		Arch:     "arm64-v8a",
		Features: map[string]bool{"has_custom_resolution": true},
	}
	cases := []struct {
		name  string
		rules []Rule
		want  bool
	}{
		{"empty rules allow", nil, true},
		{"allow linux", []Rule{{Action: "allow", OS: &OSRule{Name: "linux"}}}, true},
		{"allow windows only", []Rule{{Action: "allow", OS: &OSRule{Name: "windows"}}}, false},
		{"allow all then deny osx", []Rule{{Action: "allow"}, {Action: "deny", OS: &OSRule{Name: "osx"}}}, true},
		{"allow all then deny linux", []Rule{{Action: "allow"}, {Action: "deny", OS: &OSRule{Name: "linux"}}}, false},
		{"feature enabled", []Rule{{Action: "allow", Features: map[string]bool{"has_custom_resolution": true}}}, true},
		{"feature disabled", []Rule{{Action: "allow", Features: map[string]bool{"is_demo_user": true}}}, false},
		{"arch x86 only", []Rule{{Action: "allow", OS: &OSRule{Name: "linux", Arch: "x86"}}}, false},
		{"arch arm64", []Rule{{Action: "allow", OS: &OSRule{Name: "linux", Arch: "arm64"}}}, true},
	}
	for _, tc := range cases {
		if got := Evaluate(tc.rules, env); got != tc.want {
			t.Errorf("%s: Evaluate = %v, want %v", tc.name, got, tc.want)
		}
	}
}

func TestNormalizeNames(t *testing.T) {
	osCases := map[string]string{"android": "linux", "Linux": "linux", "win": "windows", "macOS": "osx", "darwin": "osx"}
	for in, want := range osCases {
		if got := NormalizeOS(in); got != want {
			t.Errorf("NormalizeOS(%q) = %q, want %q", in, got, want)
		}
	}
	archCases := map[string]string{"aarch64": "arm64", "arm64-v8a": "arm64", "amd64": "x86_64", "i686": "x86", "armv7l": "arm"}
	for in, want := range archCases {
		if got := NormalizeArch(in); got != want {
			t.Errorf("NormalizeArch(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestArgUnmarshalAndRoundTrip(t *testing.T) {
	raw := `["--username","${auth_player_name}",{"rules":[{"action":"allow","features":{"has_custom_resolution":true}}],"value":["--width","${resolution_width}"]},{"rules":[{"action":"allow"}],"value":"--demo"}]`
	var args []Arg
	if err := json.Unmarshal([]byte(raw), &args); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if len(args) != 4 {
		t.Fatalf("len = %d, want 4", len(args))
	}
	if len(args[0].Values) != 1 || args[0].Values[0] != "--username" || len(args[0].Rules) != 0 {
		t.Errorf("args[0] = %+v", args[0])
	}
	if len(args[2].Rules) != 1 || len(args[2].Values) != 2 || args[2].Values[1] != "${resolution_width}" {
		t.Errorf("args[2] = %+v", args[2])
	}
	if len(args[3].Values) != 1 || args[3].Values[0] != "--demo" {
		t.Errorf("args[3] = %+v", args[3])
	}
	out, err := json.Marshal(args)
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	var again []Arg
	if err := json.Unmarshal(out, &again); err != nil {
		t.Fatalf("re-unmarshal: %v", err)
	}
	if len(again) != len(args) || again[2].Values[1] != "${resolution_width}" || len(again[2].Rules) != 1 {
		t.Errorf("round trip mismatch: %+v", again)
	}
}

func TestParseCoord(t *testing.T) {
	c, err := ParseCoord("org.lwjgl:lwjgl:3.3.3")
	if err != nil {
		t.Fatal(err)
	}
	if got, want := c.Path(), "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"; got != want {
		t.Errorf("Path = %q, want %q", got, want)
	}
	c, err = ParseCoord("net.minecraftforge:forge:1.20.1-47.2.0:universal")
	if err != nil {
		t.Fatal(err)
	}
	if got, want := c.Path(), "net/minecraftforge/forge/1.20.1-47.2.0/forge-1.20.1-47.2.0-universal.jar"; got != want {
		t.Errorf("Path = %q, want %q", got, want)
	}
	if c.Key() != "net.minecraftforge:forge:universal" {
		t.Errorf("Key = %q", c.Key())
	}
	c, err = ParseCoord("de.oceanlabs.mcp:mcp_config:1.20.1@zip")
	if err != nil {
		t.Fatal(err)
	}
	if got, want := c.Path(), "de/oceanlabs/mcp/mcp_config/1.20.1/mcp_config-1.20.1.zip"; got != want {
		t.Errorf("Path = %q, want %q", got, want)
	}
	if _, err := ParseCoord("bad"); err == nil {
		t.Error("expected error for bad coordinate")
	}
}

const vanillaFixture = `{
  "id": "1.21.4",
  "type": "release",
  "mainClass": "net.minecraft.client.main.Main",
  "assets": "19",
  "assetIndex": {"id": "19", "sha1": "aa", "size": 100, "totalSize": 200, "url": "https://piston-meta.mojang.com/v1/packages/aa/19.json"},
  "downloads": {"client": {"sha1": "cc", "size": 1000, "url": "https://piston-data.mojang.com/v1/objects/cc/client.jar"}},
  "javaVersion": {"component": "java-runtime-delta", "majorVersion": 21},
  "libraries": [
    {"name": "com.mojang:brigadier:1.3.10", "downloads": {"artifact": {"path": "com/mojang/brigadier/1.3.10/brigadier-1.3.10.jar", "sha1": "b1", "size": 10, "url": "https://libraries.minecraft.net/com/mojang/brigadier/1.3.10/brigadier-1.3.10.jar"}}},
    {"name": "org.ow2.asm:asm:9.6", "downloads": {"artifact": {"path": "org/ow2/asm/asm/9.6/asm-9.6.jar", "sha1": "a96", "size": 100, "url": "https://libraries.minecraft.net/org/ow2/asm/asm/9.6/asm-9.6.jar"}}},
    {"name": "org.lwjgl:lwjgl:3.3.3",
     "downloads": {
       "artifact": {"path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar", "sha1": "l1", "size": 20, "url": "https://libraries.minecraft.net/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"},
       "classifiers": {"natives-linux": {"path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar", "sha1": "n1", "size": 5, "url": "https://libraries.minecraft.net/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar"}}
     },
     "natives": {"linux": "natives-linux"},
     "extract": {"exclude": ["META-INF/"]},
     "rules": [{"action": "allow", "os": {"name": "linux"}}]},
    {"name": "ca.weblite:java-objc-bridge:1.1", "rules": [{"action": "allow", "os": {"name": "osx"}}], "downloads": {"artifact": {"path": "ca/weblite/java-objc-bridge/1.1/java-objc-bridge-1.1.jar", "sha1": "o1", "size": 30, "url": "https://libraries.minecraft.net/ca/weblite/java-objc-bridge/1.1/java-objc-bridge-1.1.jar"}}}
  ],
  "arguments": {
    "jvm": ["-Djava.library.path=${natives_directory}", "-Dminecraft.launcher.brand=${launcher_name}", "-cp", "${classpath}"],
    "game": ["--username", "${auth_player_name}", "--version", "${version_name}", {"rules": [{"action": "allow", "features": {"has_custom_resolution": true}}], "value": ["--width", "${resolution_width}", "--height", "${resolution_height}"]}]
  },
  "logging": {"client": {"argument": "-Dlog4j.configurationFile=${path}", "type": "log4j2-xml", "file": {"id": "client-1.12.xml", "sha1": "lg", "size": 50, "url": "https://piston-data.mojang.com/v1/objects/lg/client-1.12.xml"}}}
}`

const fabricFixture = `{
  "id": "fabric-loader-0.16.9-1.21.4",
  "inheritsFrom": "1.21.4",
  "type": "release",
  "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
  "arguments": {"jvm": ["-DFabricMcEmu=net.minecraft.client.main.Main"], "game": []},
  "libraries": [
    {"name": "org.ow2.asm:asm:9.7", "url": "https://maven.fabricmc.net/"},
    {"name": "net.fabricmc:fabric-loader:0.16.9", "url": "https://maven.fabricmc.net/"}
  ]
}`

func TestResolveFabricOnTopOfVanilla(t *testing.T) {
	var vanilla, fabric VersionJSON
	if err := json.Unmarshal([]byte(vanillaFixture), &vanilla); err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal([]byte(fabricFixture), &fabric); err != nil {
		t.Fatal(err)
	}
	res, err := Resolve(&fabric, &vanilla)
	if err != nil {
		t.Fatal(err)
	}
	if res.ID != "fabric-loader-0.16.9-1.21.4" {
		t.Errorf("ID = %q", res.ID)
	}
	if res.JarID != "1.21.4" {
		t.Errorf("JarID = %q, want vanilla id", res.JarID)
	}
	if res.MainClass != "net.fabricmc.loader.impl.launch.knot.KnotClient" {
		t.Errorf("MainClass = %q", res.MainClass)
	}
	if res.JavaVersion == nil || res.JavaVersion.MajorVersion != 21 || res.JavaVersion.Component != "java-runtime-delta" {
		t.Errorf("JavaVersion = %+v", res.JavaVersion)
	}
	if res.Client == nil || res.Client.SHA1 != "cc" {
		t.Errorf("Client = %+v", res.Client)
	}
	if res.AssetIndex == nil || res.AssetIndex.ID != "19" {
		t.Errorf("AssetIndex = %+v", res.AssetIndex)
	}

	// Libraries: fabric libs first, asm 9.7 overrides 9.6, vanilla libs kept.
	var names []string
	for _, l := range res.Libraries {
		names = append(names, l.Name)
	}
	want := []string{
		"org.ow2.asm:asm:9.7",
		"net.fabricmc:fabric-loader:0.16.9",
		"com.mojang:brigadier:1.3.10",
		"org.lwjgl:lwjgl:3.3.3",
		"ca.weblite:java-objc-bridge:1.1",
	}
	if len(names) != len(want) {
		t.Fatalf("libraries = %v, want %v", names, want)
	}
	for i := range want {
		if names[i] != want[i] {
			t.Errorf("library[%d] = %q, want %q", i, names[i], want[i])
		}
	}

	// JVM args: vanilla first, then loader tweaks.
	if len(res.JVMArgs) != 5 {
		t.Fatalf("JVMArgs len = %d, want 5", len(res.JVMArgs))
	}
	if res.JVMArgs[0].Values[0] != "-Djava.library.path=${natives_directory}" {
		t.Errorf("first jvm arg = %v", res.JVMArgs[0].Values)
	}
	if res.JVMArgs[4].Values[0] != "-DFabricMcEmu=net.minecraft.client.main.Main" {
		t.Errorf("last jvm arg = %v", res.JVMArgs[4].Values)
	}
	if len(res.GameArgs) != 5 {
		t.Errorf("GameArgs len = %d, want 5", len(res.GameArgs))
	}
}

func TestLibraryArtifactFromURLOnly(t *testing.T) {
	lib := Library{Name: "net.fabricmc:fabric-loader:0.16.9", URL: "https://maven.fabricmc.net/"}
	art, err := lib.Artifact()
	if err != nil {
		t.Fatal(err)
	}
	if art.Path != "net/fabricmc/fabric-loader/0.16.9/fabric-loader-0.16.9.jar" {
		t.Errorf("Path = %q", art.Path)
	}
	if art.URL != "https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.9/fabric-loader-0.16.9.jar" {
		t.Errorf("URL = %q", art.URL)
	}
	if art.SHA1 != "" {
		t.Errorf("SHA1 = %q, want empty", art.SHA1)
	}
}

func TestLibraryNative(t *testing.T) {
	var vanilla VersionJSON
	if err := json.Unmarshal([]byte(vanillaFixture), &vanilla); err != nil {
		t.Fatal(err)
	}
	var lwjgl Library
	for _, l := range vanilla.Libraries {
		if l.Name == "org.lwjgl:lwjgl:3.3.3" {
			lwjgl = l
		}
	}
	nat, extract := lwjgl.Native(Env{OS: "linux", Arch: "arm64"})
	if nat == nil {
		t.Fatal("expected a natives artifact for linux")
	}
	if nat.Path != "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar" || nat.SHA1 != "n1" || nat.Size != 5 {
		t.Errorf("native = %+v", nat)
	}
	if extract == nil || len(extract.Exclude) != 1 || extract.Exclude[0] != "META-INF/" {
		t.Errorf("extract = %+v", extract)
	}
	if nat, _ := lwjgl.Native(Env{OS: "windows", Arch: "x86_64"}); nat != nil {
		t.Errorf("expected no natives for windows, got %+v", nat)
	}
	// Old manifests use natives-linux-${arch} classifiers.
	old := Library{Name: "org.lwjgl.lwjgl:lwjgl-platform:2.9.4", Natives: map[string]string{"windows": "natives-windows-${arch}"}}
	nat, _ = old.Native(Env{OS: "windows", Arch: "x86_64"})
	if nat == nil || nat.Path != "org/lwjgl/lwjgl/lwjgl-platform/2.9.4/lwjgl-platform-2.9.4-natives-windows-64.jar" {
		t.Errorf("old native = %+v", nat)
	}
}

func TestVersionManifestFind(t *testing.T) {
	raw := `{"latest":{"release":"1.21.4","snapshot":"25w02a"},"versions":[
		{"id":"25w02a","type":"snapshot","url":"https://example.invalid/snap.json","sha1":"s"},
		{"id":"1.21.4","type":"release","url":"https://example.invalid/rel.json","sha1":"r"}
	]}`
	m, err := ParseVersionManifest([]byte(raw))
	if err != nil {
		t.Fatal(err)
	}
	rel, err := m.LatestRelease()
	if err != nil || rel.ID != "1.21.4" {
		t.Fatalf("LatestRelease = %+v, %v", rel, err)
	}
	snap, err := m.Find("snapshot")
	if err != nil || snap.ID != "25w02a" {
		t.Fatalf("Find(snapshot) = %+v, %v", snap, err)
	}
	if _, err := m.Find("1.0.0"); err == nil {
		t.Error("expected error for unknown version")
	}
	if _, err := ParseVersionManifest([]byte(`{"latest":{},"versions":[]}`)); err == nil {
		t.Error("expected error for empty manifest")
	}
}
