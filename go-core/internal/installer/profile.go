// Package installer runs the Forge / NeoForge install processors (jarsplitter,
// installertools, binarypatcher, ...) described by an installer's
// install_profile.json. It is the post-download step of modded launches: the
// vanilla + loader libraries are downloaded first, then the processors produce
// the patched client jar and the generated artifacts the loader needs.
package installer

import (
	"archive/zip"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"strings"
)

// DataValue is one entry of install_profile.json "data". Newer profiles map
// both sides, older ones store a single string.
type DataValue struct {
	Client string
	Server string
}

// UnmarshalJSON accepts "value" and {"client": "...", "server": "..."}.
func (d *DataValue) UnmarshalJSON(b []byte) error {
	trimmed := strings.TrimSpace(string(b))
	if strings.HasPrefix(trimmed, `"`) {
		var s string
		if err := json.Unmarshal(b, &s); err != nil {
			return err
		}
		d.Client, d.Server = s, s
		return nil
	}
	var obj struct {
		Client string `json:"client"`
		Server string `json:"server"`
	}
	if err := json.Unmarshal(b, &obj); err != nil {
		return err
	}
	d.Client, d.Server = obj.Client, obj.Server
	return nil
}

// Processor is one install step.
type Processor struct {
	Sides     []string          `json:"sides,omitempty"`
	Jar       string            `json:"jar"`
	Classpath []string          `json:"classpath,omitempty"`
	Args      []string          `json:"args"`
	Outputs   map[string]string `json:"outputs,omitempty"`
}

// Profile is the subset of install_profile.json the launcher needs.
// It covers both the modern format (spec 1, "json": "/version.json") and the
// legacy 1.12 format ("install"/"versionInfo" embedded objects).
type Profile struct {
	Spec       int                  `json:"spec,omitempty"`
	Version    string               `json:"version,omitempty"`
	Minecraft  string               `json:"minecraft,omitempty"`
	Data       map[string]DataValue `json:"data,omitempty"`
	Processors []Processor          `json:"processors,omitempty"`
}

// ParseProfile parses install_profile.json.
func ParseProfile(data []byte) (*Profile, error) {
	var p Profile
	if err := json.Unmarshal(data, &p); err != nil {
		return nil, fmt.Errorf("installer: parse install profile: %w", err)
	}
	if len(p.Processors) == 0 && p.Minecraft == "" && p.Version == "" {
		return nil, errors.New("installer: profile has neither processors nor version info")
	}
	for i, proc := range p.Processors {
		if strings.TrimSpace(proc.Jar) == "" {
			return nil, fmt.Errorf("installer: processor %d has no jar", i)
		}
	}
	return &p, nil
}

// ReadInstallerJar extracts install_profile.json and, when present, version.json
// from a Forge/NeoForge installer jar. versionJSON is nil for legacy installers
// that embed the version info inside install_profile.json.
func ReadInstallerJar(jarPath string) (profileJSON []byte, versionJSON []byte, err error) {
	r, err := zip.OpenReader(jarPath)
	if err != nil {
		return nil, nil, fmt.Errorf("installer: open installer jar: %w", err)
	}
	defer r.Close()
	for _, f := range r.File {
		switch strings.TrimPrefix(f.Name, "/") {
		case "install_profile.json":
			profileJSON, err = readZipFile(f)
			if err != nil {
				return nil, nil, err
			}
		case "version.json":
			versionJSON, err = readZipFile(f)
			if err != nil {
				return nil, nil, err
			}
		}
	}
	if len(profileJSON) == 0 {
		return nil, nil, errors.New("installer: installer jar has no install_profile.json")
	}
	return profileJSON, versionJSON, nil
}

// ExtractJarEntry copies one entry (for example "data/client.lzma") out of the
// installer jar into destDir and returns the absolute path of the extracted file.
func ExtractJarEntry(jarPath, entry, destDir string) (string, error) {
	name := strings.TrimPrefix(strings.ReplaceAll(entry, "\\", "/"), "/")
	r, err := zip.OpenReader(jarPath)
	if err != nil {
		return "", fmt.Errorf("installer: open installer jar: %w", err)
	}
	defer r.Close()
	for _, f := range r.File {
		if strings.TrimPrefix(f.Name, "/") != name {
			continue
		}
		data, err := readZipFile(f)
		if err != nil {
			return "", err
		}
		target := destDir + "/" + name
		if err := writeFile(target, data); err != nil {
			return "", err
		}
		return target, nil
	}
	return "", fmt.Errorf("installer: installer jar has no entry %q", entry)
}

func readZipFile(f *zip.File) ([]byte, error) {
	rc, err := f.Open()
	if err != nil {
		return nil, err
	}
	defer rc.Close()
	return io.ReadAll(rc)
}
