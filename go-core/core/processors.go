package core

import (
	"context"
	"errors"
	"strings"

	"github.com/igorekragnar-botcreator/Astra-Launcher/go-core/internal/installer"
)

// ProcessorRequest is the JSON contract of nativeRunProcessors. It describes
// the Forge / NeoForge install processors step: which installer jar (or
// pre-extracted install_profile.json) to run against which libraries dir.
type ProcessorRequest struct {
	JavaPath            string `json:"javaPath"`
	InstallerJar        string `json:"installerJar,omitempty"`
	LibrariesDir        string `json:"librariesDir"`
	WorkDir             string `json:"workDir,omitempty"`
	Side                string `json:"side,omitempty"`        // "client" (default) or "server"
	ProfileJSON         string `json:"profileJson,omitempty"` // overrides the profile embedded in the jar
	DryRun              bool   `json:"dryRun,omitempty"`      // resolve commands without spawning Java
	SkipCompletedOutput bool   `json:"skipCompletedOutput,omitempty"`
}

// ProcessorResult reports how many processors ran, were skipped for this side
// and had their declared outputs verified.
type ProcessorResult struct {
	Ran      int                      `json:"ran"`
	Skipped  int                      `json:"skipped"`
	Verified int                      `json:"verified"`
	Log      []string                 `json:"log,omitempty"`
	Commands []installer.PlannedCommand `json:"commands,omitempty"`
}

// RunProcessors executes the install processors of a Forge/NeoForge installer.
// emit receives processor_start / processor_log / processor_done events and
// may be nil.
func RunProcessors(ctx context.Context, req ProcessorRequest, emit func(installer.Event)) (*ProcessorResult, error) {
	if strings.TrimSpace(req.JavaPath) == "" {
		return nil, errors.New("core: javaPath is required")
	}
	if strings.TrimSpace(req.LibrariesDir) == "" {
		return nil, errors.New("core: librariesDir is required")
	}
	var profileJSON []byte
	if strings.TrimSpace(req.ProfileJSON) != "" {
		profileJSON = []byte(req.ProfileJSON)
	} else {
		if strings.TrimSpace(req.InstallerJar) == "" {
			return nil, errors.New("core: installerJar or profileJson is required")
		}
		p, _, err := installer.ReadInstallerJar(req.InstallerJar)
		if err != nil {
			return nil, err
		}
		profileJSON = p
	}
	profile, err := installer.ParseProfile(profileJSON)
	if err != nil {
		return nil, err
	}
	res, err := installer.Run(ctx, installer.Options{
		JavaPath:            req.JavaPath,
		LibrariesDir:        req.LibrariesDir,
		InstallerJar:        req.InstallerJar,
		WorkDir:             req.WorkDir,
		Profile:             profile,
		Side:                req.Side,
		Emit:                emit,
		DryRun:              req.DryRun,
		SkipCompletedOutput: req.SkipCompletedOutput,
	})
	if res == nil {
		return nil, err
	}
	return &ProcessorResult{
		Ran:      res.Ran,
		Skipped:  res.Skipped,
		Verified: res.Verified,
		Log:      res.Log,
		Commands: res.Commands,
	}, err
}
