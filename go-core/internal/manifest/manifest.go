package manifest

import (
	"encoding/json"
	"fmt"
	"strings"
)

// ParseVersionManifest parses version_manifest_v2.json and validates the parts
// the launcher depends on.
func ParseVersionManifest(data []byte) (*VersionManifest, error) {
	var m VersionManifest
	if err := json.Unmarshal(data, &m); err != nil {
		return nil, fmt.Errorf("manifest: parse version manifest: %w", err)
	}
	if len(m.Versions) == 0 {
		return nil, fmt.Errorf("manifest: version manifest has no versions")
	}
	for i, v := range m.Versions {
		if v.ID == "" || v.URL == "" {
			return nil, fmt.Errorf("manifest: version entry %d is missing id or url", i)
		}
	}
	return &m, nil
}

// LatestRelease returns the entry for latest.release.
func (m *VersionManifest) LatestRelease() (*VersionEntry, error) {
	return m.Find(m.Latest.Release)
}

// LatestSnapshot returns the entry for latest.snapshot.
func (m *VersionManifest) LatestSnapshot() (*VersionEntry, error) {
	return m.Find(m.Latest.Snapshot)
}

// Find returns the entry with the given id. The aliases "latest",
// "latest-release", "release", "latest-snapshot" and "snapshot" are accepted.
func (m *VersionManifest) Find(id string) (*VersionEntry, error) {
	switch strings.ToLower(strings.TrimSpace(id)) {
	case "latest", "latest-release", "release":
		id = m.Latest.Release
	case "latest-snapshot", "snapshot":
		id = m.Latest.Snapshot
	}
	for i := range m.Versions {
		if m.Versions[i].ID == id {
			entry := m.Versions[i]
			return &entry, nil
		}
	}
	return nil, fmt.Errorf("manifest: version %q not found", id)
}
