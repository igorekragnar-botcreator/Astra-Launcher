package core

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path"
	"path/filepath"
	"strings"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/download"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

const resourcesBase = "https://resources.download.minecraft.net/"

// PlanOptions tunes plan generation.
type PlanOptions struct {
	// Env decides which rule-gated libraries and natives apply. Defaults to
	// Android: OS "linux", Arch "arm64".
	Env manifest.Env `json:"env,omitempty"`
	// Mirror appends a BMCLAPI mirror URL as a fallback to every task whose
	// host has a known mirror. The official URL is always tried first.
	Mirror bool `json:"mirror,omitempty"`
}

// NativesJar is a natives classifier jar that must be extracted after download.
type NativesJar struct {
	Path    string   `json:"path"` // relative to the download root, e.g. libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar
	Exclude []string `json:"exclude,omitempty"`
}

// Plan is the full set of files needed to launch a version.
type Plan struct {
	Tasks      []download.Task `json:"tasks"`
	Natives    []NativesJar    `json:"natives,omitempty"`
	TotalBytes int64           `json:"totalBytes"`
}

// PlanFor turns a resolved version (plus optionally the already downloaded
// asset index json) into download tasks: client jar, allowed libraries, their
// natives jars, the asset index, the log4j config and every asset object.
func PlanFor(v *manifest.Resolved, dirs Dirs, assetIndexJSON string, opts PlanOptions) (*Plan, error) {
	if v == nil {
		return nil, errors.New("core: nil version")
	}
	env := opts.Env
	if env.OS == "" {
		env.OS = "linux"
	}
	if env.Arch == "" {
		env.Arch = "arm64"
	}
	jarID := v.JarID
	if jarID == "" {
		jarID = v.ID
	}

	p := &Plan{}
	seen := make(map[string]bool, 64)
	add := func(t download.Task) {
		if t.Path == "" || seen[t.Path] {
			return
		}
		seen[t.Path] = true
		p.Tasks = append(p.Tasks, t)
		if t.Size > 0 {
			p.TotalBytes += t.Size
		}
	}

	if v.Client == nil || v.Client.URL == "" {
		return nil, fmt.Errorf("core: version %s has no client download", v.ID)
	}
	add(taskFor("versions/"+jarID+"/"+jarID+".jar", v.Client.URL, v.Client.SHA1, v.Client.Size, opts.Mirror))

	for _, lib := range v.Libraries {
		if !lib.Allowed(env) {
			continue
		}
		art, err := lib.Artifact()
		if err != nil {
			return nil, fmt.Errorf("core: library %s: %w", lib.Name, err)
		}
		if art.URL != "" && art.Path != "" {
			add(taskFor("libraries/"+art.Path, art.URL, art.SHA1, art.Size, opts.Mirror))
		}
		if nat, extract := lib.Native(env); nat != nil && nat.URL != "" && nat.Path != "" {
			rel := "libraries/" + nat.Path
			add(taskFor(rel, nat.URL, nat.SHA1, nat.Size, opts.Mirror))
			nj := NativesJar{Path: rel}
			if extract != nil {
				nj.Exclude = append(nj.Exclude, extract.Exclude...)
			}
			p.Natives = append(p.Natives, nj)
		}
	}

	if v.AssetIndex != nil && v.AssetIndex.URL != "" {
		add(taskFor("assets/indexes/"+v.AssetIndex.ID+".json", v.AssetIndex.URL, v.AssetIndex.SHA1, v.AssetIndex.Size, opts.Mirror))
	}
	if v.Logging != nil && v.Logging.Client != nil && v.Logging.Client.File.URL != "" {
		f := v.Logging.Client.File
		add(taskFor("assets/log_configs/"+f.ID, f.URL, f.SHA1, f.Size, opts.Mirror))
	}
	if strings.TrimSpace(assetIndexJSON) != "" {
		assetTasks, err := PlanAssets(assetIndexJSON, opts.Mirror)
		if err != nil {
			return nil, err
		}
		for _, t := range assetTasks {
			add(t)
		}
	}
	return p, nil
}

type assetIndexFile struct {
	Objects map[string]struct {
		Hash string `json:"hash"`
		Size int64  `json:"size"`
	} `json:"objects"`
	Virtual        bool `json:"virtual,omitempty"`
	MapToResources bool `json:"map_to_resources,omitempty"`
}

// LegacyAssetLayout describes the pre-1.7.3 asset layout flags of an asset index.
type LegacyAssetLayout struct {
	Virtual        bool `json:"virtual"`
	MapToResources bool `json:"mapToResources"`
}

// ParseLegacyAssetLayout reads the "virtual" and "map_to_resources" flags of
// an asset index json. Both are false for modern indexes.
func ParseLegacyAssetLayout(indexJSON string) (LegacyAssetLayout, error) {
	var idx assetIndexFile
	if err := json.Unmarshal([]byte(indexJSON), &idx); err != nil {
		return LegacyAssetLayout{}, fmt.Errorf("core: parse asset index: %w", err)
	}
	return LegacyAssetLayout{Virtual: idx.Virtual, MapToResources: idx.MapToResources}, nil
}

// MaterializeLegacyAssets recreates the pre-1.7.3 asset layout the game reads:
// "virtual" indexes are exposed under <assetsDir>/virtual/<name>,
// "map_to_resources" indexes under <gameDir>/resources/<name>. Objects are
// copied from <assetsDir>/objects/<xx>/<hash>; existing files with the right
// size are left alone. It returns the number of files copied.
func MaterializeLegacyAssets(indexJSON, assetsDir, gameDir string) (int, error) {
	var idx assetIndexFile
	if err := json.Unmarshal([]byte(indexJSON), &idx); err != nil {
		return 0, fmt.Errorf("core: parse asset index: %w", err)
	}
	if !idx.Virtual && !idx.MapToResources {
		return 0, nil
	}
	base := filepath.Join(gameDir, "resources")
	if idx.Virtual {
		base = filepath.Join(assetsDir, "virtual")
	}
	copied := 0
	for name, obj := range idx.Objects {
		h := strings.ToLower(strings.TrimSpace(obj.Hash))
		if len(h) < 2 {
			continue
		}
		rel := path.Clean(strings.ReplaceAll(name, "\\", "/"))
		if rel == "." || rel == ".." || strings.HasPrefix(rel, "../") || strings.HasPrefix(rel, "/") {
			continue
		}
		src := filepath.Join(assetsDir, "objects", h[:2], h)
		dst := filepath.Join(base, filepath.FromSlash(rel))
		if info, err := os.Stat(dst); err == nil && (obj.Size == 0 || info.Size() == obj.Size) {
			continue
		}
		if err := copyFile(src, dst); err != nil {
			return copied, err
		}
		copied++
	}
	return copied, nil
}

func copyFile(src, dst string) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	if err := os.MkdirAll(filepath.Dir(dst), 0o755); err != nil {
		return err
	}
	out, err := os.Create(dst)
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, in); err != nil {
		_ = out.Close()
		return err
	}
	return out.Close()
}

// PlanAssets builds download tasks for every object of an asset index json.
// Paths are relative to the game root: assets/objects/<xx>/<hash>.
func PlanAssets(indexJSON string, mirror bool) ([]download.Task, error) {
	var idx assetIndexFile
	if err := json.Unmarshal([]byte(indexJSON), &idx); err != nil {
		return nil, fmt.Errorf("core: parse asset index: %w", err)
	}
	tasks := make([]download.Task, 0, len(idx.Objects))
	for _, obj := range idx.Objects {
		h := strings.ToLower(strings.TrimSpace(obj.Hash))
		if len(h) < 2 {
			continue
		}
		rel := "assets/objects/" + h[:2] + "/" + h
		tasks = append(tasks, taskFor(rel, resourcesBase+h[:2]+"/"+h, h, obj.Size, mirror))
	}
	return tasks, nil
}

func taskFor(relPath, url, sha1 string, size int64, mirror bool) download.Task {
	t := download.Task{
		Path: relPath,
		URLs: []string{url},
		SHA1: strings.ToLower(strings.TrimSpace(sha1)),
		Size: size,
	}
	if mirror {
		if m, ok := MirrorURL(url); ok {
			t.URLs = append(t.URLs, m)
		}
	}
	return t
}

// mirrorHosts maps official hosts to BMCLAPI equivalents. Only hosts whose
// BMCLAPI layout is well known are listed; everything else is left untouched.
var mirrorHosts = map[string]string{
	"piston-meta.mojang.com":           "bmclapi2.bangbang93.com",
	"launchermeta.mojang.com":          "bmclapi2.bangbang93.com",
	"launcher.mojang.com":              "bmclapi2.bangbang93.com",
	"libraries.minecraft.net":          "bmclapi2.bangbang93.com/maven",
	"maven.fabricmc.net":               "bmclapi2.bangbang93.com/maven",
	"maven.minecraftforge.net":         "bmclapi2.bangbang93.com/maven",
	"maven.neoforged.net":              "bmclapi2.bangbang93.com/maven",
	"resources.download.minecraft.net": "bmclapi2.bangbang93.com/assets",
}

// MirrorURL returns the BMCLAPI mirror URL for an official download URL.
func MirrorURL(raw string) (string, bool) {
	scheme, rest, ok := strings.Cut(raw, "://")
	if !ok {
		return "", false
	}
	host, pathPart, _ := strings.Cut(rest, "/")
	target, ok := mirrorHosts[strings.ToLower(host)]
	if !ok {
		return "", false
	}
	if pathPart == "" {
		return scheme + "://" + target, true
	}
	return scheme + "://" + target + "/" + pathPart, true
}
