package manifest

import (
	"encoding/json"
	"fmt"
	"strings"
)

// Arg is one entry of arguments.game / arguments.jvm. In Mojang manifests an
// entry is either a plain string or an object {"rules": [...], "value": "..."}
// where value may also be an array of strings.
type Arg struct {
	Rules  []Rule
	Values []string
}

// UnmarshalJSON accepts both the string and the object form.
func (a *Arg) UnmarshalJSON(data []byte) error {
	trimmed := strings.TrimSpace(string(data))
	if strings.HasPrefix(trimmed, `"`) {
		var s string
		if err := json.Unmarshal(data, &s); err != nil {
			return err
		}
		a.Rules = nil
		a.Values = []string{s}
		return nil
	}
	var obj struct {
		Rules []Rule          `json:"rules"`
		Value json.RawMessage `json:"value"`
	}
	if err := json.Unmarshal(data, &obj); err != nil {
		return err
	}
	a.Rules = obj.Rules
	raw := strings.TrimSpace(string(obj.Value))
	switch {
	case strings.HasPrefix(raw, `"`):
		var s string
		if err := json.Unmarshal(obj.Value, &s); err != nil {
			return err
		}
		a.Values = []string{s}
	case strings.HasPrefix(raw, "["):
		var list []string
		if err := json.Unmarshal(obj.Value, &list); err != nil {
			return err
		}
		a.Values = list
	default:
		return fmt.Errorf("manifest: unsupported argument value %s", raw)
	}
	return nil
}

// MarshalJSON keeps the compact form for plain strings and emits the object
// form for conditional arguments. The result round-trips through UnmarshalJSON,
// which is what the Kotlin bridge relies on.
func (a Arg) MarshalJSON() ([]byte, error) {
	if len(a.Rules) == 0 && len(a.Values) == 1 {
		return json.Marshal(a.Values[0])
	}
	values := a.Values
	if values == nil {
		values = []string{}
	}
	return json.Marshal(struct {
		Rules []Rule   `json:"rules,omitempty"`
		Value []string `json:"value"`
	}{Rules: a.Rules, Value: values})
}

// VersionManifest is version_manifest_v2.json.
type VersionManifest struct {
	Latest   LatestVersion  `json:"latest"`
	Versions []VersionEntry `json:"versions"`
}

// LatestVersion holds the ids the manifest currently points at.
type LatestVersion struct {
	Release  string `json:"release"`
	Snapshot string `json:"snapshot"`
}

// VersionEntry is one row of the manifest's versions array.
type VersionEntry struct {
	ID              string `json:"id"`
	Type            string `json:"type"`
	URL             string `json:"url"`
	Time            string `json:"time"`
	ReleaseTime     string `json:"releaseTime"`
	SHA1            string `json:"sha1"`
	ComplianceLevel int    `json:"complianceLevel"`
}

// AssetIndex points at the asset index json of a version.
type AssetIndex struct {
	ID        string `json:"id"`
	SHA1      string `json:"sha1"`
	Size      int64  `json:"size"`
	TotalSize int64  `json:"totalSize"`
	URL       string `json:"url"`
}

// Download is a single downloadable file from version.json.
type Download struct {
	Path string `json:"path,omitempty"`
	SHA1 string `json:"sha1,omitempty"`
	Size int64  `json:"size,omitempty"`
	URL  string `json:"url,omitempty"`
}

// Artifact is a maven artifact described by a library entry.
type Artifact struct {
	Path string `json:"path,omitempty"`
	SHA1 string `json:"sha1,omitempty"`
	Size int64  `json:"size,omitempty"`
	URL  string `json:"url,omitempty"`
}

// LibraryDownloads is the "downloads" object of a library.
type LibraryDownloads struct {
	Artifact    *Artifact           `json:"artifact,omitempty"`
	Classifiers map[string]Artifact `json:"classifiers,omitempty"`
}

// Extract lists paths a launcher must not extract from a natives jar.
type Extract struct {
	Exclude []string `json:"exclude,omitempty"`
}

// Library is one entry of version.json "libraries".
type Library struct {
	Name      string            `json:"name"`
	Downloads *LibraryDownloads `json:"downloads,omitempty"`
	URL       string            `json:"url,omitempty"`
	Natives   map[string]string `json:"natives,omitempty"`
	Extract   *Extract          `json:"extract,omitempty"`
	Rules     []Rule            `json:"rules,omitempty"`
	SHA1      string            `json:"sha1,omitempty"`
	Size      int64             `json:"size,omitempty"`
}

// Arguments holds the conditional argument lists of modern versions.
type Arguments struct {
	Game []Arg `json:"game,omitempty"`
	JVM  []Arg `json:"jvm,omitempty"`
}

// JavaVersion is the runtime requirement of a version.
type JavaVersion struct {
	Component    string `json:"component"`
	MajorVersion int    `json:"majorVersion"`
}

// Logging configures the log4j configuration file Mojang ships with a version.
type Logging struct {
	Client *LoggingClient `json:"client,omitempty"`
}

// LoggingClient describes the client log configuration.
type LoggingClient struct {
	Argument string  `json:"argument"`
	File     LogFile `json:"file"`
	Type     string  `json:"type"`
}

// LogFile is the downloadable log4j configuration.
type LogFile struct {
	ID   string `json:"id"`
	SHA1 string `json:"sha1"`
	Size int64  `json:"size"`
	URL  string `json:"url"`
}

// VersionJSON is a version.json (vanilla, Fabric profile, Forge/NeoForge
// version json, ...). Only fields the core needs are modelled; unknown fields
// are ignored by encoding/json.
type VersionJSON struct {
	ID                     string              `json:"id"`
	Type                   string              `json:"type,omitempty"`
	InheritsFrom           string              `json:"inheritsFrom,omitempty"`
	MainClass              string              `json:"mainClass,omitempty"`
	Assets                 string              `json:"assets,omitempty"`
	AssetIndex             *AssetIndex         `json:"assetIndex,omitempty"`
	Downloads              map[string]Download `json:"downloads,omitempty"`
	Libraries              []Library           `json:"libraries,omitempty"`
	Arguments              *Arguments          `json:"arguments,omitempty"`
	MinecraftArguments     string              `json:"minecraftArguments,omitempty"`
	JavaVersion            *JavaVersion        `json:"javaVersion,omitempty"`
	Logging                *Logging            `json:"logging,omitempty"`
	ReleaseTime            string              `json:"releaseTime,omitempty"`
	Time                   string              `json:"time,omitempty"`
	ComplianceLevel        int                 `json:"complianceLevel,omitempty"`
	MinimumLauncherVersion int                 `json:"minimumLauncherVersion,omitempty"`
}
