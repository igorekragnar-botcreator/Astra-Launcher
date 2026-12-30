// Package javaruntime detects installed Java runtimes, picks the right one for
// a Minecraft version and parses Mojang's java-runtime index.
package javaruntime

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"
)

// Info describes one installed Java runtime.
type Info struct {
	Home      string `json:"home"`
	JavaPath  string `json:"javaPath"`
	Version   string `json:"version"`
	Major     int    `json:"major"`
	Arch      string `json:"arch"`
	OS        string `json:"os"`
	Component string `json:"component,omitempty"`
	Source    string `json:"source"` // "release" (release file) or "exec" (java -version)
}

// Inspect reads the runtime at home. It prefers the "release" file that every
// modern JDK/JRE ships (fast, no process spawn) and falls back to running
// "java -version" when the file is missing or unreadable.
func Inspect(home string) (*Info, error) {
	if strings.TrimSpace(home) == "" {
		return nil, errors.New("javaruntime: empty java home")
	}
	home = filepath.Clean(home)
	info := &Info{
		Home:      home,
		JavaPath:  javaBinary(home),
		Component: filepath.Base(home),
	}
	if data, err := os.ReadFile(filepath.Join(home, "release")); err == nil {
		props := ParseReleaseFile(string(data))
		info.Version = props["JAVA_VERSION"]
		info.Arch = props["OS_ARCH"]
		info.OS = props["OS_NAME"]
		info.Major = MajorOf(info.Version)
		info.Source = "release"
		if info.Major > 0 {
			return info, nil
		}
	}
	if _, err := os.Stat(info.JavaPath); err != nil {
		return nil, fmt.Errorf("javaruntime: %s has no release file and no java binary (%w)", home, err)
	}
	out, err := runVersion(info.JavaPath)
	if err != nil {
		return nil, err
	}
	version, major, err := ParseVersionOutput(out)
	if err != nil {
		return nil, err
	}
	info.Version = version
	info.Major = major
	info.Source = "exec"
	return info, nil
}

// ParseReleaseFile parses the KEY="value" lines of a JDK release file.
func ParseReleaseFile(content string) map[string]string {
	props := make(map[string]string)
	for _, line := range strings.Split(content, "\n") {
		line = strings.TrimSpace(strings.TrimSuffix(line, "\r"))
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		key, value, ok := strings.Cut(line, "=")
		if !ok {
			continue
		}
		props[strings.TrimSpace(key)] = strings.Trim(strings.TrimSpace(value), `"`)
	}
	return props
}

var versionRe = regexp.MustCompile(`version "([^"]+)"`)

// ParseVersionOutput extracts the version from the output of "java -version".
func ParseVersionOutput(out string) (string, int, error) {
	m := versionRe.FindStringSubmatch(out)
	if m == nil {
		return "", 0, fmt.Errorf("javaruntime: cannot parse java -version output")
	}
	major := MajorOf(m[1])
	if major == 0 {
		return "", 0, fmt.Errorf("javaruntime: unsupported java version %q", m[1])
	}
	return m[1], major, nil
}

// MajorOf converts a version string to the Java major version: "1.8.0_411" -> 8,
// "17.0.9" -> 17, "21" -> 21.
func MajorOf(version string) int {
	v := strings.TrimSpace(strings.TrimPrefix(strings.TrimSpace(version), "v"))
	if v == "" {
		return 0
	}
	parts := strings.FieldsFunc(v, func(r rune) bool {
		return r == '.' || r == '_' || r == '-' || r == '+'
	})
	if len(parts) == 0 {
		return 0
	}
	first, err := strconv.Atoi(parts[0])
	if err != nil {
		return 0
	}
	if first == 1 && len(parts) > 1 {
		second, err := strconv.Atoi(parts[1])
		if err != nil {
			return 0
		}
		return second
	}
	return first
}

// Store is a directory of runtimes (one sub-directory per runtime, each with
// bin/java and a release file), e.g. <filesDir>/runtimes.
type Store struct {
	Root string
}

// Scan lists usable runtimes sorted by major version, newest first.
func (s *Store) Scan() ([]Info, error) {
	if strings.TrimSpace(s.Root) == "" {
		return nil, errors.New("javaruntime: empty runtimes directory")
	}
	entries, err := os.ReadDir(s.Root)
	if err != nil {
		return nil, err
	}
	var out []Info
	for _, e := range entries {
		if !e.IsDir() {
			continue
		}
		home := filepath.Join(s.Root, e.Name())
		if _, err := os.Stat(javaBinary(home)); err != nil {
			continue
		}
		info, err := Inspect(home)
		if err != nil {
			continue
		}
		info.Component = e.Name()
		out = append(out, *info)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Major != out[j].Major {
			return out[i].Major > out[j].Major
		}
		return out[i].Component < out[j].Component
	})
	return out, nil
}

// Select picks the runtime for the required major version:
//  1. an exact major match (preferring the requested component name);
//  2. otherwise the smallest installed major that is newer than required
//     (a Java 21 runtime can run a version that asks for 17);
//  3. otherwise an error listing what is installed.
//
// When arch is set, runtimes built for another architecture are ignored.
func Select(candidates []Info, requiredMajor int, component, arch string) (*Info, error) {
	if len(candidates) == 0 {
		return nil, errors.New("javaruntime: no java runtimes installed")
	}
	pool := candidates
	if arch != "" {
		filtered := make([]Info, 0, len(candidates))
		for _, c := range candidates {
			if c.Arch == "" || NormalizeArch(c.Arch) == NormalizeArch(arch) {
				filtered = append(filtered, c)
			}
		}
		if len(filtered) == 0 {
			return nil, fmt.Errorf("javaruntime: no java runtime matches arch %s (installed: %s)", arch, summarize(candidates))
		}
		pool = filtered
	}
	if requiredMajor <= 0 {
		best := pool[0]
		for _, c := range pool[1:] {
			if c.Major > best.Major {
				best = c
			}
		}
		return &best, nil
	}
	var exact []Info
	for _, c := range pool {
		if c.Major == requiredMajor {
			exact = append(exact, c)
		}
	}
	if len(exact) > 0 {
		if component != "" {
			for i := range exact {
				if exact[i].Component == component {
					info := exact[i]
					return &info, nil
				}
			}
		}
		info := exact[0]
		return &info, nil
	}
	sorted := make([]Info, len(pool))
	copy(sorted, pool)
	sort.Slice(sorted, func(i, j int) bool { return sorted[i].Major < sorted[j].Major })
	for i := range sorted {
		if sorted[i].Major >= requiredMajor {
			info := sorted[i]
			return &info, nil
		}
	}
	return nil, fmt.Errorf("javaruntime: no java runtime for major %d (installed: %s)", requiredMajor, summarize(pool))
}

// NormalizeArch maps runtime architecture strings to a canonical value.
func NormalizeArch(arch string) string {
	switch strings.ToLower(strings.TrimSpace(arch)) {
	case "aarch64", "arm64", "arm64-v8a", "armv8":
		return "arm64"
	case "amd64", "x86_64", "x64":
		return "x86_64"
	case "x86", "i386", "i686":
		return "x86"
	case "arm", "arm32", "armv7", "armv7l":
		return "arm"
	}
	return strings.ToLower(strings.TrimSpace(arch))
}

func summarize(list []Info) string {
	if len(list) == 0 {
		return "none"
	}
	parts := make([]string, 0, len(list))
	for _, c := range list {
		label := c.Component
		if label == "" {
			label = filepath.Base(c.Home)
		}
		parts = append(parts, fmt.Sprintf("%s=%d(%s,%s)", label, c.Major, c.Arch, c.Version))
	}
	return strings.Join(parts, ", ")
}

func javaBinary(home string) string {
	if _, err := os.Stat(filepath.Join(home, "bin", "java.exe")); err == nil {
		return filepath.Join(home, "bin", "java.exe")
	}
	return filepath.Join(home, "bin", "java")
}

func runVersion(javaPath string) (string, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, javaPath, "-version")
	out, err := cmd.CombinedOutput()
	text := string(out)
	if err != nil && strings.TrimSpace(text) == "" {
		return "", fmt.Errorf("javaruntime: run %s -version: %w", javaPath, err)
	}
	return text, nil
}
