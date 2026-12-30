package manifest

import (
	"errors"
	"fmt"
	"strings"
)

// DefaultLibrariesURL is the maven repository Mojang libraries are served from.
const DefaultLibrariesURL = "https://libraries.minecraft.net/"

// Coord is a parsed maven coordinate: group:artifact:version[:classifier][@ext].
type Coord struct {
	Group      string
	Artifact   string
	Version    string
	Classifier string
	Extension  string
}

// ParseCoord parses "org.lwjgl:lwjgl:3.3.3", "net.minecraftforge:forge:1.20.1-47.2.0:universal"
// or "de.oceanlabs.mcp:mcp_config:1.20.1@zip".
func ParseCoord(name string) (Coord, error) {
	c := Coord{Extension: "jar"}
	rest := strings.TrimSpace(name)
	if rest == "" {
		return c, errors.New("manifest: empty maven coordinate")
	}
	if i := strings.IndexByte(rest, '@'); i >= 0 {
		c.Extension = rest[i+1:]
		rest = rest[:i]
	}
	parts := strings.Split(rest, ":")
	switch len(parts) {
	case 3:
		c.Group, c.Artifact, c.Version = parts[0], parts[1], parts[2]
	case 4:
		c.Group, c.Artifact, c.Version, c.Classifier = parts[0], parts[1], parts[2], parts[3]
	default:
		return c, fmt.Errorf("manifest: invalid maven coordinate %q", name)
	}
	if c.Group == "" || c.Artifact == "" || c.Version == "" || c.Extension == "" {
		return c, fmt.Errorf("manifest: invalid maven coordinate %q", name)
	}
	return c, nil
}

// Path returns the repository-relative path of the artifact:
// group/path/artifact/version/artifact-version[-classifier].ext
func (c Coord) Path() string {
	file := c.Artifact + "-" + c.Version
	if c.Classifier != "" {
		file += "-" + c.Classifier
	}
	file += "." + c.Extension
	return strings.ReplaceAll(c.Group, ".", "/") + "/" + c.Artifact + "/" + c.Version + "/" + file
}

// Key identifies the library independent of its version. Used to let a child
// version (Fabric / Forge) override a library version from its parent.
func (c Coord) Key() string {
	if c.Classifier != "" {
		return c.Group + ":" + c.Artifact + ":" + c.Classifier
	}
	return c.Group + ":" + c.Artifact
}

// Allowed reports whether the library applies to env.
func (l Library) Allowed(env Env) bool {
	return Evaluate(l.Rules, env)
}

// Artifact returns the main jar of the library that belongs on the classpath.
// It understands both Mojang's "downloads.artifact" form and the Fabric /
// Forge form where only "name" + "url" (maven base) are present.
func (l Library) Artifact() (*Artifact, error) {
	if l.Downloads != nil && l.Downloads.Artifact != nil {
		a := *l.Downloads.Artifact
		if a.Path == "" {
			c, err := ParseCoord(l.Name)
			if err != nil {
				return nil, err
			}
			a.Path = c.Path()
		}
		if a.URL == "" && l.URL != "" {
			a.URL = JoinURL(l.URL, a.Path)
		}
		if a.SHA1 == "" {
			a.SHA1 = l.SHA1
		}
		if a.Size == 0 {
			a.Size = l.Size
		}
		return &a, nil
	}
	if l.Name == "" {
		return nil, errors.New("manifest: library has neither downloads.artifact nor name")
	}
	c, err := ParseCoord(l.Name)
	if err != nil {
		return nil, err
	}
	base := l.URL
	if base == "" {
		base = DefaultLibrariesURL
	}
	return &Artifact{
		Path: c.Path(),
		URL:  JoinURL(base, c.Path()),
		SHA1: l.SHA1,
		Size: l.Size,
	}, nil
}

// Native returns the natives classifier jar for env, if this library ships
// one. The second result is the extract block of the library.
func (l Library) Native(env Env) (*Artifact, *Extract) {
	classifier := ""
	if len(l.Natives) > 0 {
		osName := NormalizeOS(env.OS)
		classifier = l.Natives[osName]
		if classifier == "" && osName == "linux" {
			// Android: some old manifests only ship a generic "linux" entry.
			classifier = l.Natives["linux"]
		}
		classifier = strings.ReplaceAll(classifier, "${arch}", archBits(env.Arch))
	}
	if classifier == "" {
		return nil, nil
	}
	if l.Downloads != nil && l.Downloads.Classifiers != nil {
		if a, ok := l.Downloads.Classifiers[classifier]; ok {
			art := a
			if art.Path == "" {
				if c, err := ParseCoord(l.Name); err == nil {
					c.Classifier = classifier
					art.Path = c.Path()
				}
			}
			if art.URL == "" && l.URL != "" {
				art.URL = JoinURL(l.URL, art.Path)
			}
			return &art, l.Extract
		}
	}
	c, err := ParseCoord(l.Name)
	if err != nil {
		return nil, nil
	}
	c.Classifier = classifier
	base := l.URL
	if base == "" {
		base = DefaultLibrariesURL
	}
	return &Artifact{
		Path: c.Path(),
		URL:  JoinURL(base, c.Path()),
	}, l.Extract
}

// JoinURL joins a repository base and a relative path with exactly one slash.
func JoinURL(base, rel string) string {
	if base == "" {
		return rel
	}
	if rel == "" {
		return base
	}
	return strings.TrimRight(base, "/") + "/" + strings.TrimLeft(rel, "/")
}

func archBits(arch string) string {
	switch NormalizeArch(arch) {
	case "arm64", "x86_64":
		return "64"
	default:
		return "32"
	}
}
