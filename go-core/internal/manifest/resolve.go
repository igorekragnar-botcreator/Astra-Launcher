package manifest

import (
	"errors"
	"fmt"
)

// Resolved is the flattened result of merging a version.json with its parents
// (vanilla <- Fabric profile, vanilla <- Forge/NeoForge version json, ...).
// The first element of the chain is the child, the last one the vanilla base.
type Resolved struct {
	ID          string       `json:"id"`
	Type        string       `json:"type,omitempty"`
	MainClass   string       `json:"mainClass"`
	Assets      string       `json:"assets,omitempty"`
	AssetIndex  *AssetIndex  `json:"assetIndex,omitempty"`
	Client      *Download    `json:"client,omitempty"`
	Libraries   []Library    `json:"libraries"`
	JVMArgs     []Arg        `json:"jvmArgs"`
	GameArgs    []Arg        `json:"gameArgs"`
	LegacyArgs  string       `json:"legacyArgs,omitempty"`
	JavaVersion *JavaVersion `json:"javaVersion,omitempty"`
	Logging     *Logging     `json:"logging,omitempty"`
	JarID       string       `json:"jarId,omitempty"`
	Inherits    []string     `json:"inherits,omitempty"`
}

// Resolve merges a chain of version jsons. chain[0] is the version being
// launched (the most specific one), the last element is the vanilla base.
//
// Merge rules (same as the official launcher and mainstream third-party ones):
//   - scalar fields (mainClass, assetIndex, javaVersion, logging, client
//     download) are taken from the first version that defines them, child first;
//   - libraries are concatenated child-first and de-duplicated by
//     group:artifact[:classifier], so a loader can override a vanilla library;
//   - arguments are concatenated base-first, then child (vanilla args come
//     first, loader tweaks are appended);
//   - the client jar always lives under the base version id (JarID).
func Resolve(chain ...*VersionJSON) (*Resolved, error) {
	if len(chain) == 0 || chain[0] == nil {
		return nil, errors.New("manifest: empty version chain")
	}
	out := &Resolved{ID: chain[0].ID}
	for _, v := range chain {
		if v == nil {
			return nil, errors.New("manifest: nil version in chain")
		}
		if out.MainClass == "" {
			out.MainClass = v.MainClass
		}
		if out.Type == "" {
			out.Type = v.Type
		}
		if out.Assets == "" {
			out.Assets = v.Assets
		}
		if out.AssetIndex == nil && v.AssetIndex != nil {
			ai := *v.AssetIndex
			out.AssetIndex = &ai
		}
		if out.Client == nil {
			if d, ok := v.Downloads["client"]; ok {
				dd := d
				out.Client = &dd
			}
		}
		if out.JavaVersion == nil && v.JavaVersion != nil {
			jv := *v.JavaVersion
			out.JavaVersion = &jv
		}
		if out.Logging == nil && v.Logging != nil {
			out.Logging = v.Logging
		}
		if out.LegacyArgs == "" && v.MinecraftArguments != "" {
			out.LegacyArgs = v.MinecraftArguments
		}
		if v.InheritsFrom != "" {
			out.Inherits = append(out.Inherits, v.InheritsFrom)
		}
	}
	if out.MainClass == "" {
		return nil, fmt.Errorf("manifest: version %q has no mainClass", out.ID)
	}

	seen := make(map[string]bool)
	for _, v := range chain {
		for _, lib := range v.Libraries {
			key := lib.Name
			if c, err := ParseCoord(lib.Name); err == nil {
				key = c.Key()
			}
			if seen[key] {
				continue
			}
			seen[key] = true
			out.Libraries = append(out.Libraries, lib)
		}
	}

	for i := len(chain) - 1; i >= 0; i-- {
		v := chain[i]
		if v.Arguments == nil {
			continue
		}
		out.JVMArgs = append(out.JVMArgs, v.Arguments.JVM...)
		out.GameArgs = append(out.GameArgs, v.Arguments.Game...)
	}

	base := chain[len(chain)-1]
	out.JarID = base.ID
	if out.JarID == "" {
		out.JarID = out.ID
	}
	return out, nil
}
