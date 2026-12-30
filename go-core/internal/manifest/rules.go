package manifest

import (
	"regexp"
	"strings"
)

// Rule is one entry of a Mojang "rules" array. An empty rules array means
// "always allowed". Otherwise the last matching rule decides the outcome and
// the default (nothing matched) is "disallowed".
type Rule struct {
	Action   string          `json:"action"`
	OS       *OSRule         `json:"os,omitempty"`
	Features map[string]bool `json:"features,omitempty"`
}

// OSRule restricts a rule to an operating system, architecture and/or version.
type OSRule struct {
	Name    string `json:"name,omitempty"`
	Version string `json:"version,omitempty"`
	Arch    string `json:"arch,omitempty"`
}

// Env is the environment rules are evaluated against. On Android the launcher
// should use OS "linux" (the JVM sees Linux) and Arch "arm64".
type Env struct {
	OS        string          `json:"os"`
	Arch      string          `json:"arch"`
	OSVersion string          `json:"osVersion,omitempty"`
	Features  map[string]bool `json:"features,omitempty"`
}

// NormalizeOS maps the names used across manifests and launchers to the three
// values Mojang rules understand: windows, osx, linux. Android runs the Linux
// build of Minecraft, so it maps to "linux".
func NormalizeOS(name string) string {
	switch strings.ToLower(strings.TrimSpace(name)) {
	case "win", "windows":
		return "windows"
	case "mac", "macos", "osx", "darwin":
		return "osx"
	case "linux", "android":
		return "linux"
	}
	return strings.ToLower(strings.TrimSpace(name))
}

// NormalizeArch maps Go / JVM / Mojang architecture names to the values used
// in manifest rules: x86, x86_64, arm64, arm.
func NormalizeArch(arch string) string {
	switch strings.ToLower(strings.TrimSpace(arch)) {
	case "aarch64", "arm64", "arm64-v8a", "armv8", "armv8l":
		return "arm64"
	case "amd64", "x86_64", "x64", "x86-64":
		return "x86_64"
	case "386", "x86", "i386", "i686", "x86-32":
		return "x86"
	case "arm", "armv7", "armv7l", "armeabi-v7a", "armeabi":
		return "arm"
	}
	return strings.ToLower(strings.TrimSpace(arch))
}

// Matches reports whether the rule applies to env.
func (r Rule) Matches(env Env) bool {
	if r.OS != nil {
		if r.OS.Name != "" && NormalizeOS(r.OS.Name) != NormalizeOS(env.OS) {
			return false
		}
		if r.OS.Arch != "" && NormalizeArch(r.OS.Arch) != NormalizeArch(env.Arch) {
			return false
		}
		if r.OS.Version != "" {
			re, err := regexp.Compile(r.OS.Version)
			if err != nil || env.OSVersion == "" || !re.MatchString(env.OSVersion) {
				return false
			}
		}
	}
	for key, want := range r.Features {
		if env.Features[key] != want {
			return false
		}
	}
	return true
}

// Evaluate applies a rules array to env. No rules means allowed.
func Evaluate(rules []Rule, env Env) bool {
	if len(rules) == 0 {
		return true
	}
	allowed := false
	for _, r := range rules {
		if r.Matches(env) {
			allowed = strings.EqualFold(r.Action, "allow")
		}
	}
	return allowed
}
