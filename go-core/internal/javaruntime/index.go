package javaruntime

import (
	"encoding/json"
	"errors"
	"fmt"
	"sort"
	"strconv"
	"strings"
)

// IndexURL is Mojang's index of downloadable Java runtimes (all platforms).
const IndexURL = "https://launchermeta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json"

// PlatformLinux is the index platform key Android uses: Mojang ships Linux
// arm64 runtimes and Android runs ELF binaries from the Linux build.
const PlatformLinux = "linux"

// Index is component -> platform -> available builds.
type Index map[string]map[string][]IndexEntry

// IndexEntry is one downloadable runtime build.
type IndexEntry struct {
	Manifest struct {
		SHA1 string `json:"sha1"`
		Size int64  `json:"size"`
		URL  string `json:"url"`
	} `json:"manifest"`
	Version struct {
		Name     string `json:"name"`
		Released string `json:"released"`
	} `json:"version"`
}

// ParseIndex parses Mojang's all.json runtime index.
func ParseIndex(data []byte) (Index, error) {
	var idx Index
	if err := json.Unmarshal(data, &idx); err != nil {
		return nil, fmt.Errorf("javaruntime: parse runtime index: %w", err)
	}
	if len(idx) == 0 {
		return nil, errors.New("javaruntime: runtime index is empty")
	}
	return idx, nil
}

// Pick returns the newest build of component for platform. For Android arm64
// use platform "linux".
func (idx Index) Pick(component, platform string) (*IndexEntry, error) {
	platforms, ok := idx[component]
	if !ok {
		return nil, fmt.Errorf("javaruntime: component %q is not in the index", component)
	}
	entries := platforms[platform]
	if len(entries) == 0 {
		return nil, fmt.Errorf("javaruntime: component %q has no build for platform %q", component, platform)
	}
	sorted := make([]IndexEntry, len(entries))
	copy(sorted, entries)
	sort.SliceStable(sorted, func(i, j int) bool {
		return compareVersions(sorted[i].Version.Name, sorted[j].Version.Name) > 0
	})
	best := sorted[0]
	return &best, nil
}

// Components lists the component names available in the index.
func (idx Index) Components() []string {
	names := make([]string, 0, len(idx))
	for name := range idx {
		names = append(names, name)
	}
	sort.Strings(names)
	return names
}

// compareVersions compares dotted numeric versions such as "21.0.5" and
// "17.0.9+8". Non-numeric suffixes are ignored.
func compareVersions(a, b string) int {
	pa := numericParts(a)
	pb := numericParts(b)
	for i := 0; i < len(pa) || i < len(pb); i++ {
		var va, vb int
		if i < len(pa) {
			va = pa[i]
		}
		if i < len(pb) {
			vb = pb[i]
		}
		if va != vb {
			if va > vb {
				return 1
			}
			return -1
		}
	}
	return 0
}

func numericParts(v string) []int {
	v = strings.SplitN(v, "+", 2)[0]
	fields := strings.FieldsFunc(v, func(r rune) bool { return r == '.' || r == '_' || r == '-' })
	out := make([]int, 0, len(fields))
	for _, f := range fields {
		n, err := strconv.Atoi(f)
		if err != nil {
			break
		}
		out = append(out, n)
	}
	return out
}
