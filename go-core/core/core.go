// Package core is the facade the JNI bridge and the CLI talk to. It wires the
// manifest, download, launch, javaruntime and game packages together and keeps
// the JSON contracts stable for the Kotlin side.
package core

import (
	"archive/zip"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path"
	"path/filepath"
	"strings"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/download"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/launch"
	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/manifest"
)

// Version is the go-core version reported to the Kotlin layer.
const Version = "1.0.0"

// Dirs resolves the standard .minecraft layout below one root directory.
// Every path produced by Plan is relative to Root, so a single download
// directory covers libraries, assets and versions.
type Dirs struct {
	Root string
}

// NewDirs returns the layout for root.
func NewDirs(root string) Dirs {
	return Dirs{Root: filepath.Clean(root)}
}

func (d Dirs) VersionsDir() string         { return filepath.Join(d.Root, "versions") }
func (d Dirs) LibrariesDir() string        { return filepath.Join(d.Root, "libraries") }
func (d Dirs) AssetsDir() string           { return filepath.Join(d.Root, "assets") }
func (d Dirs) VersionDir(id string) string { return filepath.Join(d.VersionsDir(), id) }
func (d Dirs) CrashDir() string            { return filepath.Join(d.Root, "crash-reports") }
func (d Dirs) LogDir() string              { return filepath.Join(d.Root, "logs") }
func (d Dirs) ClientJar(jarID string) string {
	return filepath.Join(d.VersionsDir(), jarID, jarID+".jar")
}
func (d Dirs) VersionJSON(id string) string { return filepath.Join(d.VersionsDir(), id, id+".json") }
func (d Dirs) NativesDir(id, arch string) string {
	return filepath.Join(d.VersionsDir(), id, "natives-"+arch)
}

// Resolve parses a version.json (and the optional parent json it inherits
// from) into a flattened manifest.Resolved. For Fabric profiles and Forge /
// NeoForge version jsons pass the loader json as versionJSON and the vanilla
// version json it names in "inheritsFrom" as parentJSON.
func Resolve(versionJSON, parentJSON string) (*manifest.Resolved, error) {
	var v manifest.VersionJSON
	if err := json.Unmarshal([]byte(versionJSON), &v); err != nil {
		return nil, fmt.Errorf("core: parse version json: %w", err)
	}
	chain := []*manifest.VersionJSON{&v}
	if strings.TrimSpace(parentJSON) != "" {
		var p manifest.VersionJSON
		if err := json.Unmarshal([]byte(parentJSON), &p); err != nil {
			return nil, fmt.Errorf("core: parse parent version json: %w", err)
		}
		chain = append(chain, &p)
	} else if v.InheritsFrom != "" {
		return nil, fmt.Errorf("core: version %q inherits from %q but no parent json was supplied", v.ID, v.InheritsFrom)
	}
	return manifest.Resolve(chain...)
}

// LaunchRequest is the JSON contract of nativeBuildLaunch.
type LaunchRequest struct {
	Resolved        json.RawMessage     `json:"resolved"`
	VersionID       string              `json:"versionId,omitempty"`
	Root            string              `json:"root"`
	JavaPath        string              `json:"javaPath"`
	NativesDir      string              `json:"nativesDir,omitempty"`
	ClientJar       string              `json:"clientJar,omitempty"`
	Account         launch.Account      `json:"account"`
	Memory          launch.MemoryConfig `json:"memory"`
	GCProfile       string              `json:"gcProfile,omitempty"`
	Width           int                 `json:"width,omitempty"`
	Height          int                 `json:"height,omitempty"`
	Demo            bool                `json:"demo,omitempty"`
	LauncherName    string              `json:"launcherName,omitempty"`
	LauncherVersion string              `json:"launcherVersion,omitempty"`
	ExtraJVMArgs    []string            `json:"extraJvmArgs,omitempty"`
	ExtraGameArgs   []string            `json:"extraGameArgs,omitempty"`
	Features        map[string]bool     `json:"features,omitempty"`
	OS              string              `json:"os,omitempty"`
	Arch            string              `json:"arch,omitempty"`
	// LegacyAssets switches ${game_assets} to <assets>/virtual for pre-1.7.3
	// versions whose asset index is "virtual" (see MaterializeLegacyAssets).
	LegacyAssets bool `json:"legacyAssets,omitempty"`
}

// BuildLaunch builds the java command line from a resolved version.
func BuildLaunch(req LaunchRequest) (*launch.Command, error) {
	if len(req.Resolved) == 0 {
		return nil, errors.New("core: resolved version is required")
	}
	if strings.TrimSpace(req.Root) == "" {
		return nil, errors.New("core: root directory is required")
	}
	var v manifest.Resolved
	if err := json.Unmarshal(req.Resolved, &v); err != nil {
		return nil, fmt.Errorf("core: parse resolved version: %w", err)
	}
	dirs := NewDirs(req.Root)
	versionID := req.VersionID
	if versionID == "" {
		versionID = v.ID
	}
	jarID := v.JarID
	if jarID == "" {
		jarID = v.ID
	}
	arch := req.Arch
	if arch == "" {
		arch = "arm64"
	}
	nativesDir := req.NativesDir
	if nativesDir == "" {
		nativesDir = dirs.NativesDir(versionID, arch)
	}
	clientJar := req.ClientJar
	if clientJar == "" {
		clientJar = dirs.ClientJar(jarID)
	}
	legacyAssetsDir := ""
	if req.LegacyAssets {
		legacyAssetsDir = filepath.Join(dirs.AssetsDir(), "virtual")
	}
	return launch.Build(launch.Options{
		Version:         &v,
		VersionID:       versionID,
		GameDir:         dirs.VersionDir(versionID),
		AssetsDir:       dirs.AssetsDir(),
		LibrariesDir:    dirs.LibrariesDir(),
		NativesDir:      nativesDir,
		ClientJar:       clientJar,
		JavaPath:        req.JavaPath,
		Account:         req.Account,
		Memory:          req.Memory,
		GCProfile:       launch.GCProfile(req.GCProfile),
		Width:           req.Width,
		Height:          req.Height,
		Demo:            req.Demo,
		LauncherName:    req.LauncherName,
		LauncherVersion: req.LauncherVersion,
		ExtraJVMArgs:    req.ExtraJVMArgs,
		ExtraGameArgs:   req.ExtraGameArgs,
		Features:        req.Features,
		OS:              req.OS,
		Arch:            arch,
		LegacyAssetsDir: legacyAssetsDir,
	})
}

// DownloadRequest is the JSON contract of nativeDownload.
type DownloadRequest struct {
	Dir            string          `json:"dir"`
	Tasks          []download.Task `json:"tasks"`
	Natives        []NativesJar    `json:"natives,omitempty"`
	NativesDir     string          `json:"nativesDir,omitempty"`
	Workers        int             `json:"workers,omitempty"`
	Retries        int             `json:"retries,omitempty"`
	MaxBytesPerSec int64           `json:"maxBytesPerSec,omitempty"`
	Adaptive       bool            `json:"adaptive,omitempty"`
}

// Download runs the parallel downloader and, when NativesDir is set, extracts
// the natives jars listed in Natives into it.
func Download(ctx context.Context, req DownloadRequest, progress func(download.Progress)) (*download.Result, error) {
	res, err := download.Run(ctx, req.Dir, req.Tasks, download.Options{
		Workers:        req.Workers,
		Retries:        req.Retries,
		MaxBytesPerSec: req.MaxBytesPerSec,
		Adaptive:       req.Adaptive,
		Progress:       progress,
	})
	if err != nil {
		return res, err
	}
	if req.NativesDir != "" && res != nil {
		for _, n := range req.Natives {
			jar := filepath.Join(req.Dir, filepath.FromSlash(n.Path))
			if extractErr := ExtractNatives(jar, req.NativesDir, n.Exclude); extractErr != nil {
				res.Errors = append(res.Errors, download.FileError{Path: n.Path, Err: "extract: " + extractErr.Error()})
				res.Failed++
			}
		}
	}
	return res, nil
}

// ExtractNatives unpacks a natives jar into destDir, skipping directories and
// any entry whose path starts with one of the exclude prefixes (typically
// "META-INF/"). Entries that would escape destDir are ignored.
func ExtractNatives(jarPath, destDir string, exclude []string) error {
	if strings.TrimSpace(destDir) == "" {
		return errors.New("core: empty natives directory")
	}
	r, err := zip.OpenReader(jarPath)
	if err != nil {
		return err
	}
	defer r.Close()
	if err := os.MkdirAll(destDir, 0o755); err != nil {
		return err
	}
	destPrefix := filepath.Clean(destDir) + string(os.PathSeparator)
	for _, f := range r.File {
		if f.FileInfo().IsDir() {
			continue
		}
		name := path.Clean(strings.ReplaceAll(f.Name, "\\", "/"))
		if name == "." || name == ".." || strings.HasPrefix(name, "../") || strings.HasPrefix(name, "/") {
			continue
		}
		if excluded(name, exclude) {
			continue
		}
		target := filepath.Join(destDir, filepath.FromSlash(name))
		if !strings.HasPrefix(filepath.Clean(target), destPrefix) {
			continue
		}
		if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
			return err
		}
		mode := os.FileMode(0o644)
		if strings.HasSuffix(strings.ToLower(name), ".so") {
			mode = 0o755
		}
		if err := extractFile(f, target, mode); err != nil {
			return err
		}
	}
	return nil
}

func extractFile(f *zip.File, target string, mode os.FileMode) error {
	rc, err := f.Open()
	if err != nil {
		return err
	}
	defer rc.Close()
	out, err := os.OpenFile(target, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, mode)
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, rc); err != nil {
		_ = out.Close()
		return err
	}
	return out.Close()
}

func excluded(name string, exclude []string) bool {
	for _, ex := range exclude {
		ex = strings.Trim(strings.ReplaceAll(strings.TrimSpace(ex), "\\", "/"), "/")
		if ex == "" {
			continue
		}
		if name == ex || strings.HasPrefix(name, ex+"/") {
			return true
		}
	}
	return false
}
